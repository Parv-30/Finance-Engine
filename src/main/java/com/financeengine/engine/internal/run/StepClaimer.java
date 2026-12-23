package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.StepStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Leases the oldest due step to a worker. */
@Component
public class StepClaimer {

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public StepClaimer(JdbcClient jdbc, PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public Optional<ClaimedStep> claim(String workerId, Duration lease) {
        return transaction.execute(status -> {
            Instant now = Timestamps.now(clock);
            Optional<ClaimedStep> due = lockOldestDue(now, UUID.randomUUID());
            due.ifPresent(step -> lease(step, workerId, now, now.plus(lease)));
            return due;
        });
    }

    /** The heartbeat. @return false, changing nothing, if the lease is no longer this claim's */
    public boolean extendLease(ClaimedStep step, Duration lease) {
        return jdbc.sql("""
                update engine.step_run set lease_expires_at = ?
                where id = ? and status = ? and lease_token = ?
                """)
                .params(column(Timestamps.now(clock).plus(lease)), step.stepRunId(), StepStatus.RUNNING.name(),
                        step.leaseToken())
                .update() == 1;
    }

    // "of s": only the step is locked, not the run row that it shares with its other steps.
    private Optional<ClaimedStep> lockOldestDue(Instant now, UUID leaseToken) {
        return jdbc.sql("""
                select s.id, s.run_id, r.workflow_name, r.workflow_version, s.step_name, s.seq,
                       s.attempt, s.input, r.trace_id
                from engine.step_run s
                join engine.workflow_run r on r.id = s.run_id
                where s.status = ? and s.available_at <= ?
                order by s.available_at, s.created_at, s.id
                limit 1
                for update of s skip locked
                """)
                .params(StepStatus.READY.name(), column(now))
                .query((row, number) -> claimed(row, leaseToken))
                .optional();
    }

    private static ClaimedStep claimed(ResultSet row, UUID leaseToken) throws SQLException {
        return new ClaimedStep(
                row.getObject("id", UUID.class),
                row.getObject("run_id", UUID.class),
                row.getString("workflow_name"),
                row.getInt("workflow_version"),
                row.getString("step_name"),
                row.getInt("seq"),
                row.getInt("attempt") + 1,
                row.getString("input"),
                row.getString("trace_id"),
                leaseToken);
    }

    private void lease(ClaimedStep step, String workerId, Instant now, Instant expiresAt) {
        jdbc.sql("""
                update engine.step_run
                set status = ?, attempt = ?, lease_owner = ?, lease_token = ?, lease_expires_at = ?
                where id = ?
                """)
                .params(StepStatus.RUNNING.name(), step.attempt(), workerId, step.leaseToken(),
                        column(expiresAt), step.stepRunId())
                .update();
        jdbc.sql("""
                insert into engine.step_attempt (step_run_id, lease_token, attempt, worker_id, started_at)
                values (?, ?, ?, ?, ?)
                """)
                .params(step.stepRunId(), step.leaseToken(), step.attempt(), workerId, column(now))
                .update();
    }
}
