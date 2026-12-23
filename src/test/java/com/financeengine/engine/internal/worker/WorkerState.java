package com.financeengine.engine.internal.worker;

import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the worker tests read from the engine's tables. */
final class WorkerState {

    private WorkerState() {
    }

    static String stepStatus(JdbcClient jdbc, UUID runId) {
        return jdbc.sql("select status from engine.step_run where run_id = ?")
                .param(runId)
                .query(String.class)
                .single();
    }

    /** The outcome of each attempt, oldest first; "open" for none yet. */
    static List<String> outcomes(JdbcClient jdbc, UUID runId) {
        return jdbc.sql("""
                select coalesce(a.outcome, 'open') from engine.step_attempt a
                join engine.step_run s on s.id = a.step_run_id
                where s.run_id = ? order by a.started_at
                """).param(runId).query(String.class).list();
    }

    static void await(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 1000 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        if (!condition.getAsBoolean()) {
            throw new AssertionError("Still not true after 10 seconds");
        }
    }
}
