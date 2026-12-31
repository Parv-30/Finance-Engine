package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.StepStatus;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Puts a failed run back to work, for the owner's retry and for a repair's. */
public final class FailedRuns {

    private FailedRuns() {
    }

    /**
     * Makes the dead step due at the given time, in the caller's transaction.
     *
     * @return false, changing nothing, if there is no failed run with this id
     */
    public static boolean reopen(JdbcClient jdbc, UUID runId, Instant availableAt) {
        // Changing the run only while it is FAILED lets one of several retries through: the others
        // wait for its row and then no longer match. Workers never touch a DEAD step.
        int reopened = jdbc.sql("""
                update engine.workflow_run set status = ?, finished_at = null
                where id = ? and status = ?
                """)
                .params(RunStatus.RUNNING.name(), runId, RunStatus.FAILED.name())
                .update();
        if (reopened == 0) {
            return false;
        }
        requeueDeadStep(jdbc, runId, availableAt);
        return true;
    }

    // The last error and the attempt rows stay, as the history of the run.
    private static void requeueDeadStep(JdbcClient jdbc, UUID runId, Instant availableAt) {
        int requeued = jdbc.sql("""
                update engine.step_run
                set status = ?, attempt = 0, available_at = ?, finished_at = null
                where run_id = ? and status = ?
                """)
                .params(StepStatus.READY.name(), column(availableAt), runId, StepStatus.DEAD.name())
                .update();
        if (requeued != 1) {
            throw new IllegalStateException("Failed run " + runId + " has " + requeued + " dead steps");
        }
    }
}
