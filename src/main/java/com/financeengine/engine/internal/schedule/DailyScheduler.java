package com.financeengine.engine.internal.schedule;

import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The run key records which days have run, so nothing is remembered between ticks or restarts. */
@Component
class DailyScheduler {

    private final WorkflowRegistry registry;
    private final WorkflowLauncher launcher;
    private final JdbcClient jdbc;
    private final Clock clock;

    DailyScheduler(WorkflowRegistry registry, WorkflowLauncher launcher, JdbcClient jdbc, Clock clock) {
        this.registry = registry;
        this.launcher = launcher;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Starts today's run of every scheduled workflow that is ready and has none yet.
     *
     * @throws RuntimeException the first failure, after the other workflows have had their turn
     */
    void tick() {
        RuntimeException failure = null;
        for (WorkflowDefinition definition : registry.all()) {
            try {
                definition.schedule().ifPresent(schedule -> startIfDue(definition.name(), schedule));
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void startIfDue(String workflowName, Schedule schedule) {
        String runKey = "daily:" + LocalDate.ofInstant(clock.instant(), schedule.zone());
        if (!hasRun(workflowName, runKey) && schedule.readiness().isReady()) {
            launcher.start(workflowName, runKey, "{}");
        }
    }

    private boolean hasRun(String workflowName, String runKey) {
        return jdbc.sql("""
                select exists (
                    select 1 from engine.workflow_run where workflow_name = ? and run_key = ?)
                """)
                .params(workflowName, runKey)
                .query(Boolean.class)
                .single();
    }
}
