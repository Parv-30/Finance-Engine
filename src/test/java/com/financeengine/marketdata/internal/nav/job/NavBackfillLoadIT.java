package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.support.DatabaseTest;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** One full 31-day range of made-up data, larger than a real one is expected to be. */
@DatabaseTest
@DirtiesContext
class NavBackfillLoadIT {

    private static final BackfillPublisher PUBLISHER = new BackfillPublisher();
    private static final int SCHEMES = 14_000;

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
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
    private List<WorkflowDefinition> workflows;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aFullRangeLoadsWithinTheStepTimeout() throws Exception {
        PUBLISHER.schemes(SCHEMES);
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-03-31', '2025-03-20', '2025-03-20')").update();
        for (int scheme = 1; scheme <= 20; scheme++) {
            history.follow(scheme);
        }
        UUID id = jobs.startBackfill(LocalDate.parse("2024-01-01"));
        List<StepDefinition> steps = workflows.stream()
                .filter(flow -> flow.name().equals("marketdata.nav-backfill"))
                .findFirst().orElseThrow().steps();

        StepResult fetched = steps.get(0).handler().execute(context(
                "{\"jobId\":\"" + id + "\",\"sequence\":1}"));
        System.gc();
        heapPools().forEach(MemoryPoolMXBean::resetPeakUsage);
        long before = heapPools().stream().mapToLong(pool -> pool.getUsage().getUsed()).sum();
        long started = System.nanoTime();
        StepResult loaded = steps.get(1).handler().execute(context(fetched.outputJson()));
        Duration prepared = Duration.ofNanos(System.nanoTime() - started);
        transaction.executeWithoutResult(status -> loaded.writes().run());
        Duration taken = Duration.ofNanos(System.nanoTime() - started);
        long peak = heapPools().stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum();

        long bytes = jdbc.sql("select size_bytes from marketdata.nav_file").query(Long.class).single();
        System.out.printf("BACKFILL LOAD: %d bytes, prepare %d ms, total %d ms, heap before %d MB, "
                        + "peak %d MB, max heap %d MB%n", bytes, prepared.toMillis(), taken.toMillis(),
                before >> 20, peak >> 20, Runtime.getRuntime().maxMemory() >> 20);
        assertThat(taken).isLessThan(steps.get(1).timeout());
        assertThat(jdbc.sql("select count(distinct scheme_code) from marketdata.nav").query(Integer.class).single())
                .isEqualTo(20);
    }

    /** 3,000 Direct Growth funds among 14,000, then the closing reload's load of the same file. */
    @Test
    void aFullDirectGrowthRangeLoadsAndReloadsWithinTheStepTimeout() throws Exception {
        int directGrowth = 3_000;
        PUBLISHER.reset();
        PUBLISHER.schemes(SCHEMES);
        for (int scheme = 1; scheme <= SCHEMES; scheme++) {
            PUBLISHER.describe(scheme, DirectGrowthFixtures.EQUITY,
                    scheme <= directGrowth ? "Direct Plan" : "Regular Plan", "Growth");
        }
        LocalDate covered = DirectGrowthFixtures.target().plusDays(73);
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, ?, ?, ?)")
                .params(covered, covered, covered)
                .update();
        UUID id = jobs.startDirectGrowthBackfill();
        List<StepDefinition> backfill = steps("marketdata.nav-backfill");
        StepResult fetched = backfill.get(0).handler().execute(context(input(id)));

        measure("DIRECT GROWTH LOAD", backfill.get(1), fetched.outputJson());
        long stored = count("select count(*) from marketdata.nav");
        jobs.cancel(id);
        UUID reload = jobs.start(NavJobKind.RELOAD);
        measure("DIRECT GROWTH RELOAD", steps("marketdata.nav-reload").get(0), input(reload));

        assertThat(count("select count(distinct scheme_code) from marketdata.nav")).isEqualTo(directGrowth);
        assertThat(count("select count(*) from marketdata.nav")).isEqualTo(stored);
    }

    private void measure(String label, StepDefinition step, String input) throws Exception {
        System.gc();
        heapPools().forEach(MemoryPoolMXBean::resetPeakUsage);
        long before = heapPools().stream().mapToLong(pool -> pool.getUsage().getUsed()).sum();
        long started = System.nanoTime();
        StepResult result = step.handler().execute(context(input));
        Duration prepared = Duration.ofNanos(System.nanoTime() - started);
        transaction.executeWithoutResult(status -> result.writes().run());
        Duration taken = Duration.ofNanos(System.nanoTime() - started);
        long peak = heapPools().stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum();
        System.out.printf("%s: prepare %d ms, total %d ms, heap before %d MB, peak %d MB, max heap %d MB%n",
                label, prepared.toMillis(), taken.toMillis(), before >> 20, peak >> 20,
                Runtime.getRuntime().maxMemory() >> 20);
        assertThat(taken).isLessThan(step.timeout());
    }

    private List<StepDefinition> steps(String workflow) {
        return workflows.stream().filter(flow -> flow.name().equals(workflow)).findFirst().orElseThrow().steps();
    }

    private long count(String query) {
        return jdbc.sql(query).query(Long.class).single();
    }

    private static String input(UUID job) {
        return "{\"jobId\":\"" + job + "\",\"sequence\":1}";
    }

    private static List<MemoryPoolMXBean> heapPools() {
        return ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(pool -> pool.getType() == MemoryType.HEAP)
                .toList();
    }

    private static StepContext context(String input) {
        return new StepContext(UUID.randomUUID(), "step", 1, "key", input);
    }
}
