package com.financeengine.marketdata.internal.nav.job;

import static com.financeengine.marketdata.internal.nav.job.DirectGrowthFixtures.EQUITY;
import static com.financeengine.marketdata.internal.nav.job.DirectGrowthFixtures.ETF;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** A Direct Growth backfill run to its end, reload included, by the engine's workers and the relay. */
@DatabaseTest
@DirtiesContext
class NavDirectGrowthBackfillIT {

    private static final BackfillPublisher PUBLISHER = new BackfillPublisher();

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.backfill-gap", () -> "1s");
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
        registry.add("finance.engine.relay.enabled", () -> "true");
        registry.add("finance.engine.relay.poll", () -> "20ms");
    }

    @AfterAll
    static void stopPublisher() {
        PUBLISHER.close();
    }

    @Autowired
    private NavJobs jobs;

    @Autowired
    private NavHistory history;

    @Autowired
    private NavLoader loader;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void walksBackFiveYearsAndTheReloadFillsEarlierFollowedOnlyFiles() throws InterruptedException {
        LocalDate target = DirectGrowthFixtures.target();
        LocalDate covered = target.plusDays(40);
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, ?, ?, ?)")
                .params(covered, covered, covered)
                .update();
        history.follow(1);
        // As an earlier backfill of held funds left it: the Direct Growth fund's row was passed over.
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at, followed_only) "
                + "values ('earlier', 'HISTORY', 'url', 'earlier.gz', 1, '2025-02-01T00:00:00Z', true)").update();
        String date = DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH).format(covered);
        // Near the publisher's 10.1, or the reload would hold fund 2's price as a jump.
        new JobTestFiles(cache, loader, transaction).load("earlier", EQUITY,
                "1;Made-up Fund 1;Regular Plan;Growth;;;11;" + date,
                "2;Made-up Fund 2;Direct Plan;Growth;;;12;" + date,
                "3;Made-up Fund 3;Regular Plan;Growth;;;33;" + date);
        assertThat(column("select scheme_code from marketdata.nav")).containsExactly("1");
        PUBLISHER.schemes(5);
        PUBLISHER.describe(1, EQUITY, "Regular Plan", "Growth");
        PUBLISHER.describe(2, EQUITY, "Direct Plan", "Growth");
        PUBLISHER.describe(3, EQUITY, "Regular Plan", "Growth");
        PUBLISHER.describe(4, EQUITY, "Direct Plan", "IDCW");
        PUBLISHER.describe(5, ETF, "Direct Plan", "Growth");

        jobs.startDirectGrowthBackfill();
        await(() -> jobs.jobs().size() == 2
                && jobs.jobs().stream().allMatch(job -> job.status() == NavJobStatus.FINISHED));

        assertThat(PUBLISHER.requests()).containsExactly(target.plusDays(9) + ".." + target.plusDays(39),
                target + ".." + target.plusDays(30));
        assertThat(column("select distinct scheme_code from marketdata.nav order by 1")).containsExactly("1", "2");
        assertThat(column("select nav::numeric(10, 0) from marketdata.nav where scheme_code = 2 "
                + "and nav_date = '" + covered + "'")).containsExactly("12");
        assertThat(column("select count(*) from marketdata.nav_file where followed_only and direct_growth_too"))
                .containsExactly("3");
        assertThat(column("select files_from from marketdata.nav_coverage")).containsExactly(target.toString());
        assertThat(column("select history_from from marketdata.followed_scheme"))
                .containsExactly(target.toString());
    }

    private List<String> column(String query) {
        return jdbc.sql(query).query(String.class).list();
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 60_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("still waiting").isLessThan(deadline);
            Thread.sleep(20);
        }
    }
}
