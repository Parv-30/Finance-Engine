package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.StepStatus;
import com.financeengine.platform.trace.TraceContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Takes back steps whose worker stopped holding the lease, each in its own transaction. */
@Component
public class LeaseRecovery {

    private static final Logger log = LoggerFactory.getLogger(LeaseRecovery.class);

    private final StepCompleter completer;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public LeaseRecovery(StepCompleter completer, JdbcClient jdbc,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.completer = completer;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** @return how many steps were taken back */
    public int recoverExpired() {
        Instant now = Timestamps.now(clock);
        List<UUID> expired = jdbc.sql("""
                select id from engine.step_run
                where status = ? and lease_expires_at <= ?
                order by lease_expires_at, id
                """)
                .params(StepStatus.RUNNING.name(), column(now))
                .query(UUID.class)
                .list();
        return (int) expired.stream().filter(stepRunId -> recover(stepRunId, now)).count();
    }

    // One step that cannot be recovered must not hold back the rest; the next pass tries it again.
    private boolean recover(UUID stepRunId, Instant now) {
        try {
            return transaction.execute(status -> lockIfStillExpired(stepRunId, now)
                    .map(this::expire)
                    .orElse(false));
        } catch (RuntimeException e) {
            log.warn("Could not recover step run {}: {}", stepRunId, e.getClass().getName());
            return false;
        }
    }

    private boolean expire(ClaimedStep step) {
        boolean[] expired = new boolean[1];
        TraceContext.runWith(step.traceId(), () -> expired[0] = completer.expire(step));
        return expired[0];
    }

    // Skips a locked row: its holder is completing it, or another pass is recovering it.
    private Optional<ClaimedStep> lockIfStillExpired(UUID stepRunId, Instant now) {
        return jdbc.sql("""
                select s.id, s.run_id, r.workflow_name, r.workflow_version, s.step_name, s.seq,
                       s.attempt, s.input, r.trace_id, s.lease_token
                from engine.step_run s
                join engine.workflow_run r on r.id = s.run_id
                where s.id = ? and s.status = ? and s.lease_expires_at <= ?
                for update of s skip locked
                """)
                .params(stepRunId, StepStatus.RUNNING.name(), column(now))
                .query((row, number) -> expiredClaim(row))
                .optional();
    }

    private static ClaimedStep expiredClaim(ResultSet row) throws SQLException {
        return new ClaimedStep(
                row.getObject("id", UUID.class),
                row.getObject("run_id", UUID.class),
                row.getString("workflow_name"),
                row.getInt("workflow_version"),
                row.getString("step_name"),
                row.getInt("seq"),
                row.getInt("attempt"),
                row.getString("input"),
                row.getString("trace_id"),
                row.getObject("lease_token", UUID.class));
    }
}
