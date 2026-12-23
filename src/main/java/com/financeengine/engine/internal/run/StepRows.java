package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.StepStatus;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Inserts of new steps, shared by the start of a run and the completion of a step. */
final class StepRows {

    private StepRows() {
    }

    static void insertReady(JdbcClient jdbc, UUID runId, String stepName, int seq, String input, Instant now) {
        jdbc.sql("""
                insert into engine.step_run
                    (id, run_id, step_name, seq, status, attempt, available_at, input, created_at)
                values (?, ?, ?, ?, ?, 0, ?, ?, ?)
                """)
                .params(UUID.randomUUID(), runId, stepName, seq, StepStatus.READY.name(),
                        column(now), input, column(now))
                .update();
    }
}
