package com.financeengine.engine.internal.repair;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.StepStatus;
import com.financeengine.engine.internal.run.FailedRuns;
import com.financeengine.engine.internal.run.StoredError;
import com.financeengine.engine.internal.run.Timestamps;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The repair table and what a repair reads and changes of runs. Writes join the caller's
 * transaction. Whoever locks a run here does so before touching its repair rows, so that two
 * transactions never wait for each other.
 */
@Component
class RepairStore {

    record Decided(String workflow, String patchJson) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    RepairStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    Optional<String> workflowOf(UUID runId) {
        return jdbc.sql("select workflow_name from engine.workflow_run where id = ?")
                .param(runId)
                .query(String.class)
                .optional();
    }

    Optional<FailedStep> deadStep(UUID runId, String stepName) {
        return jdbc.sql("""
                select r.workflow_name, r.workflow_version, s.input, s.exception_type, s.finished_at
                from engine.step_run s
                join engine.workflow_run r on r.id = s.run_id
                where s.run_id = ? and s.step_name = ? and s.status = ?
                """)
                .params(runId, stepName, StepStatus.DEAD.name())
                .query((row, number) -> new FailedStep(runId, row.getString("workflow_name"),
                        row.getInt("workflow_version"), stepName, row.getString("input"),
                        Optional.ofNullable(row.getString("exception_type")).orElse(""),
                        instant(row, "finished_at")))
                .optional();
    }

    /** Locks the run, and answers whether the same failure is still there. */
    boolean lockIfStillDead(FailedStep step) {
        lockRun(step.runId());
        return jdbc.sql("""
                select exists (select 1 from engine.step_run
                               where run_id = ? and step_name = ? and status = ? and finished_at = ?)
                """)
                .params(step.runId(), step.step(), StepStatus.DEAD.name(), column(step.failedAt()))
                .query(Boolean.class)
                .single();
    }

    void lockRun(UUID runId) {
        jdbc.sql("select id from engine.workflow_run where id = ? for update")
                .param(runId)
                .query(UUID.class)
                .optional();
    }

    boolean hasRetried(UUID runId) {
        return jdbc.sql("select exists (select 1 from engine.repair where run_id = ? and status = ?)")
                .params(runId, RepairStatus.RETRIED.name())
                .query(Boolean.class)
                .single();
    }

    /** A second open proposal with the same signature is not stored. */
    void insert(FailedStep step, RepairStatus status, String signature, ProposedBy proposedBy, String reason,
            String patch, String evidence) {
        jdbc.sql("""
                insert into engine.repair
                    (id, run_id, workflow_name, step_name, signature, status, proposed_by, reason,
                     patch, evidence, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (workflow_name, signature) where status = 'PROPOSED' do nothing
                """)
                .params(UUID.randomUUID(), step.runId(), step.workflow(), step.step(), signature, status.name(),
                        proposedBy == null ? null : proposedBy.name(), StoredError.of(reason), patch, evidence,
                        column(Timestamps.now(clock)))
                .update();
    }

    /** @return false, changing nothing, if the run has not failed */
    boolean retry(UUID runId, Instant availableAt) {
        return FailedRuns.reopen(jdbc, runId, availableAt);
    }

    Optional<UUID> runOf(UUID repairId) {
        return jdbc.sql("select run_id from engine.repair where id = ?")
                .param(repairId)
                .query(UUID.class)
                .optional();
    }

    /** Empty, changing nothing, unless the repair is still a proposal. */
    Optional<Decided> decide(UUID repairId, RepairStatus decision, Instant at) {
        return jdbc.sql("""
                update engine.repair set status = ?, decided_at = ?
                where id = ? and status = ?
                returning workflow_name, patch
                """)
                .params(decision.name(), column(at), repairId, RepairStatus.PROPOSED.name())
                .query((row, number) -> new Decided(row.getString("workflow_name"), row.getString("patch")))
                .optional();
    }

    List<Repair> newest(int limit) {
        return jdbc.sql("""
                select id, run_id, workflow_name, step_name, status, proposed_by, reason, evidence,
                       created_at, decided_at
                from engine.repair
                order by created_at desc, id desc
                limit ?
                """)
                .param(limit)
                .query((row, number) -> repair(row))
                .list();
    }

    private static Repair repair(ResultSet row) throws SQLException {
        String proposedBy = row.getString("proposed_by");
        return new Repair(row.getObject("id", UUID.class), row.getObject("run_id", UUID.class),
                row.getString("workflow_name"), row.getString("step_name"),
                RepairStatus.valueOf(row.getString("status")),
                proposedBy == null ? null : ProposedBy.valueOf(proposedBy), row.getString("reason"),
                row.getString("evidence"), instant(row, "created_at"), instant(row, "decided_at"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }
}
