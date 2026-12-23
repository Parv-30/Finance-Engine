package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The application's own scheduler, with the schedule on. */
@DatabaseTest
@DirtiesContext
class NavScheduleIT {

    private static final FakePublisher PUBLISHER = new FakePublisher();

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.latest-url", PUBLISHER::latestUrl);
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.schedule-enabled", () -> "true");
        registry.add("finance.engine.scheduler.enabled", () -> "true");
        registry.add("finance.engine.scheduler.tick", () -> "100ms");
        registry.add("finance.engine.workers.enabled", () -> "false");
    }

    @AfterAll
    static void stopPublisher() {
        PUBLISHER.close();
    }

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theDaysRunStarts() throws InterruptedException {
        String today = "daily:" + LocalDate.now(ZoneId.of("Asia/Kolkata"));
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (runKeys().isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }

        assertThat(runKeys()).containsExactly("marketdata.nav-collection " + today);
    }

    private List<String> runKeys() {
        return jdbc.sql("select workflow_name || ' ' || run_key from engine.workflow_run")
                .query(String.class).list();
    }
}
