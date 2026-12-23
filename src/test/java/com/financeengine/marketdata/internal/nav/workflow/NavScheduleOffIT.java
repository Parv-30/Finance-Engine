package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowSummary;
import com.financeengine.support.DatabaseTest;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The application's own scheduler, with the schedule switched off. */
@DatabaseTest
@DirtiesContext
class NavScheduleOffIT {

    private static final FakePublisher PUBLISHER = new FakePublisher();

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.latest-url", PUBLISHER::latestUrl);
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.schedule-enabled", () -> "false");
        registry.add("finance.engine.scheduler.enabled", () -> "true");
        registry.add("finance.engine.scheduler.tick", () -> "50ms");
        registry.add("finance.engine.workers.enabled", () -> "false");
    }

    @AfterAll
    static void stopPublisher() {
        PUBLISHER.close();
    }

    @Autowired
    private EngineRuns runs;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void noRunStarts() throws InterruptedException {
        // Twenty ticks: the run would have been started by the first.
        Thread.sleep(1_000);

        assertThat(jdbc.sql("select count(*) from engine.workflow_run").query(Long.class).single()).isZero();
        assertThat(runs.workflows()).filteredOn(workflow -> workflow.name().equals("marketdata.nav-collection"))
                .singleElement()
                .extracting(WorkflowSummary::dailyZone)
                .isEqualTo(Optional.empty());
    }
}
