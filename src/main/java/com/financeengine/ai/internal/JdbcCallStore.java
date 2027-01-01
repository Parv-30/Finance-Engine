package com.financeengine.ai.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class JdbcCallStore implements CallStore {

    // Any fixed number that no other advisory lock of the application uses.
    private static final long ADMISSION_LOCK = 7_412_001L;

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;

    JdbcCallStore(JdbcClient jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        // Quota once spent stays recorded, and a discarded reply discarded, whatever the caller's transaction does.
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public Optional<String> reply(String requestHash) {
        return jdbc.sql("""
                select reply from ai.model_call where request_hash = ? and outcome = 'OK' and discarded_at is null
                order by requested_at desc limit 1
                """)
                .param(requestHash)
                .query(String.class)
                .optional();
    }

    @Override
    public void discard(String requestHash, Instant at) {
        transaction.executeWithoutResult(status -> jdbc.sql("""
                update ai.model_call set discarded_at = ?
                where request_hash = ? and outcome = 'OK' and discarded_at is null
                """)
                .params(column(at), requestHash)
                .update());
    }

    @Override
    public Optional<Duration> admit(NewCall call, Function<Usage, Optional<Duration>> refusal) {
        return transaction.execute(status -> {
            jdbc.sql("select pg_advisory_xact_lock(?)").param(ADMISSION_LOCK).query(row -> { });
            Optional<Duration> refused = refusal.apply(usage(call.at()));
            if (refused.isEmpty()) {
                insert(call);
            }
            return refused;
        });
    }

    @Override
    public void finish(UUID id, CallResult result) {
        transaction.executeWithoutResult(status -> jdbc.sql("""
                update ai.model_call
                set outcome = ?, http_status = ?, input_tokens = ?, output_tokens = ?, reply = ?,
                    finished_at = ?, retry_at = ?, discarded_at = ?
                where id = ?
                """)
                .params(result.outcome().name(), result.httpStatus(), result.inputTokens(),
                        result.outputTokens(), result.reply(), column(result.finishedAt()),
                        column(result.retryAt()), column(result.discardedAt()), id)
                .update());
    }

    @Override
    public Usage usage(Instant now) {
        int today = jdbc.sql("select count(*) from ai.model_call where requested_at >= ?")
                .param(column(Limits.dayStart(now)))
                .query(Integer.class)
                .single();
        List<Instant> lastMinute = jdbc.sql("""
                select requested_at from ai.model_call where requested_at > ? order by requested_at
                """)
                .param(column(now.minus(Limits.MINUTE)))
                .query((rs, row) -> instant(rs, "requested_at"))
                .list();
        List<Finished> latest = jdbc.sql("""
                select outcome, coalesce(finished_at, requested_at) as ended_at from ai.model_call
                where outcome in ('OK', 'FAILED', 'REJECTED')
                order by ended_at desc limit ?
                """)
                .param(Limits.FAILURES_BEFORE_PAUSE)
                .query((rs, row) -> new Finished(Outcome.valueOf(rs.getString("outcome")), instant(rs, "ended_at")))
                .list();
        Instant retryAt = jdbc.sql("""
                select retry_at from ai.model_call where retry_at > ? order by retry_at desc limit 1
                """)
                .param(column(now))
                .query((rs, row) -> instant(rs, "retry_at"))
                .optional()
                .orElse(null);
        return new Usage(today, lastMinute, latest, retryAt);
    }

    private void insert(NewCall call) {
        jdbc.sql("""
                insert into ai.model_call
                    (id, request_hash, purpose, model, prompt_version, requested_at, outcome)
                values (?, ?, ?, ?, ?, ?, 'PENDING')
                """)
                .params(call.id(), call.requestHash(), call.purpose(), call.model(), call.promptVersion(),
                        column(call.at()))
                .update();
    }

    private static OffsetDateTime column(Instant at) {
        return at == null ? null : at.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
