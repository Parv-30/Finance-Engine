package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** A backfill run to its end, reload included, by the engine's workers and the relay. */
@DatabaseTest
@DirtiesContext
class NavBackfillIT {

    private static final BackfillPublisher PUBLISHER = new BackfillPublisher();
    private static final Duration GAP = Duration.ofSeconds(1);

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.backfill-gap", GAP::toString);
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
    private JdbcClient jdbc;

    @Test
    void walksBackToTheTargetThenJudgesZerosInAReload() throws InterruptedException {
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-03-31', '2025-03-20', '2025-03-20')").update();
        history.follow(1);
        // Loaded with the first range, before any earlier price of the fund is stored.
        PUBLISHER.nav(1, "2025-02-17", "0");

        jobs.startBackfill(LocalDate.parse("2025-01-06"));
        await(() -> jobs.jobs().size() == 2
                && jobs.jobs().stream().allMatch(job -> job.status() == NavJobStatus.FINISHED));

        assertThat(PUBLISHER.requests()).containsExactly("2025-02-17..2025-03-19", "2025-01-17..2025-02-16",
                "2025-01-06..2025-02-05");
        for (int i = 1; i < PUBLISHER.arrivals().size(); i++) {
            assertThat(Duration.ofNanos(PUBLISHER.arrivals().get(i) - PUBLISHER.arrivals().get(i - 1)))
                    .isGreaterThanOrEqualTo(GAP);
        }
        assertThat(column("select distinct scheme_code from marketdata.nav")).containsExactly("1");
        // Every weekday from 6 January to 19 March but the zero one.
        assertThat(column("select concat_ws(' ', count(*), min(nav_date), max(nav_date)) from marketdata.nav"))
                .containsExactly("52 2025-01-06 2025-03-19");
        assertThat(column("select reason || ' ' || gap_date from marketdata.nav_held "
                + "where gap_scheme_code = 1")).containsExactly("zero NAV after a real price 2025-02-17");
        assertThat(column("select concat_ws(' ', covered_through, full_from, files_from) "
                + "from marketdata.nav_coverage")).containsExactly("2025-03-31 2025-03-20 2025-01-06");
        assertThat(column("select history_from from marketdata.followed_scheme")).containsExactly("2025-01-06");
        assertThat(column("select count(*) from marketdata.nav_file where followed_only")).containsExactly("3");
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
