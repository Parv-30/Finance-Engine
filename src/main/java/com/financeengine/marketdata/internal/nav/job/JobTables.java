package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobScope;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The SQL of the jobs. */
class JobTables {

    private static final Logger log = LoggerFactory.getLogger(JobTables.class);

    private static final String JOB =
            "select id, kind, status, sequence, target_from, cursor, created_at from marketdata.nav_job";

    private final JdbcClient jdbc;

    JobTables(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A stored file and the layout it is read with. */
    record StoredFile(NavFile file, NavLayout layout) {
    }

    /** @return false if a job of this kind is unfinished, so that none was added */
    boolean add(UUID id, NavJobKind kind, Instant at) {
        return jdbc.sql("""
                insert into marketdata.nav_job (id, kind, status, scheme_codes, sequence, created_at)
                values (?, ?, 'RUNNING',
                    coalesce((select array_agg(scheme_code) from marketdata.followed_scheme), '{}'), 1, ?)
                on conflict (kind) where status = 'RUNNING' do nothing
                """)
                .params(id, kind.name(), timestamp(at))
                .update() == 1;
    }

    /** As {@link #add} for a backfill that goes back to {@code targetFrom}. */
    boolean addBackfill(UUID id, LocalDate targetFrom, NavJobScope scope, Instant at) {
        if (!add(id, NavJobKind.BACKFILL, at)) {
            return false;
        }
        jdbc.sql("update marketdata.nav_job set target_from = ?, scope = ? where id = ?")
                .params(targetFrom, scope.name(), id)
                .update();
        return true;
    }

    NavJobScope scope(UUID id) {
        return NavJobScope.valueOf(jdbc.sql("select scope from marketdata.nav_job where id = ?")
                .param(id)
                .query(String.class)
                .single());
    }

    void markFollowedOnlyFilesForDirectGrowth() {
        jdbc.sql("update marketdata.nav_file set direct_growth_too = true where followed_only").update();
    }

    /** Keeps others from adding or changing jobs until the transaction ends. Readers are not blocked. */
    void lockAll() {
        jdbc.sql("lock table marketdata.nav_job in exclusive mode").update();
    }

    boolean anyUnfinished() {
        return jdbc.sql("select exists (select 1 from marketdata.nav_job where status = 'RUNNING')")
                .query(Boolean.class)
                .single();
    }

    /** The dates the stored files and the history cover. */
    record Coverage(LocalDate filesFrom, LocalDate coveredThrough) {
    }

    /** Empty until a range of history has been loaded. */
    Optional<Coverage> coverage() {
        return jdbc.sql("select coalesce(files_from, full_from), covered_through "
                        + "from marketdata.nav_coverage where id = 1")
                .query((row, number) -> new Coverage(row.getObject(1, LocalDate.class),
                        row.getObject(2, LocalDate.class)))
                .optional();
    }

    /**
     * Records that a request is about to be made, unless one of any job was made less than
     * {@code gap} ago, or the job is no longer at this run.
     *
     * @return false if the request may not be made
     */
    boolean claimRequest(JobStep at, Instant now, Duration gap) {
        return jdbc.sql("""
                update marketdata.nav_job set last_fetch_at = ?
                where id = ? and status = 'RUNNING' and sequence = ?
                    and not exists (select 1 from marketdata.nav_job where last_fetch_at > ?)
                """)
                .params(timestamp(now), at.jobId(), at.sequence(), timestamp(now.minus(gap)))
                .update() == 1;
    }

    /** The gap then counts from the end of the request. */
    void requestEnded(UUID id, Instant at) {
        jdbc.sql("update marketdata.nav_job set last_fetch_at = ? where id = ?").params(timestamp(at), id).update();
    }

    Optional<Instant> lastRequest() {
        return Optional.ofNullable(jdbc.sql("select max(last_fetch_at) from marketdata.nav_job")
                .query((row, number) -> row.getObject(1, OffsetDateTime.class))
                .list()
                .getFirst())
                .map(OffsetDateTime::toInstant);
    }

    /** The stored files now cover every date from {@code from}. history_from is left to a reload. */
    void reached(UUID id, LocalDate from) {
        jdbc.sql("update marketdata.nav_coverage set files_from = least(coalesce(files_from, full_from), ?) "
                        + "where id = 1")
                .param(from)
                .update();
        jdbc.sql("update marketdata.nav_job set cursor = ? where id = ?").params(from, id).update();
    }

    Optional<NavJob> job(UUID id) {
        return jdbc.sql(JOB + " where id = ?").param(id).query(JobTables::toJob).optional();
    }

    /** As {@link #job}, keeping others from changing it until the transaction ends. */
    Optional<NavJob> lock(UUID id) {
        return jdbc.sql(JOB + " where id = ? for update").param(id).query(JobTables::toJob).optional();
    }

    List<NavJob> newest(int limit) {
        return jdbc.sql(JOB + " order by created_at desc, id limit ?").param(limit).query(JobTables::toJob).list();
    }

    void setStatus(UUID id, NavJobStatus status) {
        jdbc.sql("update marketdata.nav_job set status = ? where id = ?").params(status.name(), id).update();
    }

    void advanceTo(UUID id, int sequence) {
        jdbc.sql("update marketdata.nav_job set sequence = ? where id = ?").params(sequence, id).update();
    }

    /** How many files had been fetched by then. */
    int fileCount(Instant until) {
        return jdbc.sql("select count(*) from marketdata.nav_file where fetched_at <= ?")
                .param(until.atOffset(ZoneOffset.UTC))
                .query(Integer.class)
                .single();
    }

    /** The file at this place, counted from 1, among those fetched by then, oldest first. */
    Optional<StoredFile> file(Instant until, int place) {
        return jdbc.sql("""
                select sha256, url, path, size_bytes, fetched_at, source from marketdata.nav_file
                where fetched_at <= ?
                order by fetched_at, sha256
                offset ? limit 1
                """)
                .params(until.atOffset(ZoneOffset.UTC), place - 1)
                .query((row, number) -> new StoredFile(
                        new NavFile(row.getString(1), row.getString(2), row.getString(3), row.getLong(4),
                                row.getObject(5, OffsetDateTime.class).toInstant()),
                        NavLayout.valueOf(row.getString(6))))
                .optional();
    }

    /**
     * The funds followed when the job began are now complete from where the stored files are, each
     * only as far back as its own prices run without a break ({@link HistoryCompleteness}).
     */
    void extendHistory(UUID id) {
        int broken = 0;
        for (Followed fund : followed(id)) {
            LocalDate from = HistoryCompleteness.completeFrom(priceDates(fund), fund.filesFrom(), fund.knownFrom());
            if (from.isAfter(fund.filesFrom())) {
                broken++;
            }
            if (from.isBefore(fund.knownFrom())) {
                jdbc.sql("update marketdata.followed_scheme set history_from = ? where scheme_code = ?")
                        .params(from, fund.schemeCode())
                        .update();
            }
        }
        // A count only: which funds are followed shows what the owner holds.
        if (broken > 0) {
            log.warn("Followed funds whose prices do not run unbroken from the start of the stored files: {}",
                    broken);
        }
    }

    private record Followed(int schemeCode, LocalDate filesFrom, LocalDate knownFrom) {
    }

    private List<Followed> followed(UUID job) {
        return jdbc.sql("""
                select followed.scheme_code, coalesce(coverage.files_from, coverage.full_from),
                    coalesce(followed.history_from, coverage.full_from)
                from marketdata.followed_scheme as followed, marketdata.nav_coverage as coverage,
                    marketdata.nav_job as job
                where coverage.id = 1 and job.id = ? and followed.scheme_code = any (job.scheme_codes)
                """)
                .param(job)
                .query((row, number) -> new Followed(row.getInt(1), row.getObject(2, LocalDate.class),
                        row.getObject(3, LocalDate.class)))
                .list();
    }

    private List<LocalDate> priceDates(Followed fund) {
        return jdbc.sql("""
                select nav_date from marketdata.nav
                where scheme_code = ? and nav_date >= ?
                order by nav_date
                """)
                .params(fund.schemeCode(), fund.filesFrom())
                .query((row, number) -> row.getObject(1, LocalDate.class))
                .list();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }

    private static NavJob toJob(ResultSet row, int number) throws SQLException {
        return new NavJob(row.getObject(1, UUID.class), NavJobKind.valueOf(row.getString(2)),
                NavJobStatus.valueOf(row.getString(3)), row.getInt(4), row.getObject(5, LocalDate.class),
                row.getObject(6, LocalDate.class), row.getObject(7, OffsetDateTime.class).toInstant());
    }
}
