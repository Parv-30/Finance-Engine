package com.financeengine.engine.internal.query;

import com.financeengine.engine.api.AttemptView;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunNotFailedException;
import com.financeengine.engine.api.RunNotFoundException;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepStatus;
import com.financeengine.engine.api.StepView;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowSummary;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Reads runs from the engine's tables and retries failed ones. */
@Component
class JdbcEngineRuns implements EngineRuns {

    private static final Logger log = LoggerFactory.getLogger(JdbcEngineRuns.class);

    private static final String DAILY_PREFIX = "daily:";

    private static final String RUN_COLUMNS =
            "id, workflow_name, workflow_version, run_key, status, trace_id, created_at, finished_at";

    private final WorkflowRegistry registry;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final TransactionTemplate snapshot;
    private final Clock clock;

    JdbcEngineRuns(WorkflowRegistry registry, JdbcClient jdbc,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.registry = registry;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        // A run, its steps and their attempts are read as they were at one moment.
        this.snapshot = new TransactionTemplate(transactionManager);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setReadOnly(true);
        this.clock = clock;
    }

    /** Each name once, with its latest version. */
    @Override
    public List<WorkflowSummary> workflows() {
        Map<String, LocalDate> lastScheduled = lastScheduledDates();
        return registry.all().stream()
                .map(WorkflowDefinition::name)
                .distinct()
                .sorted()
                .map(name -> new WorkflowSummary(name, registry.latest(name).orElseThrow().version(),
                        dailyZone(name), Optional.ofNullable(lastScheduled.get(name))))
                .toList();
    }

    @Override
    public List<RunSummary> runs(RunQuery query) {
        return jdbc.sql("select " + RUN_COLUMNS + """
                 from engine.workflow_run
                where (cast(:workflow as text) is null or workflow_name = :workflow)
                  and (cast(:status as text) is null or status = :status)
                order by created_at desc, id desc
                limit :limit
                """)
                .param("workflow", query.workflow().orElse(null), Types.VARCHAR)
                .param("status", query.status().map(RunStatus::name).orElse(null), Types.VARCHAR)
                .param("limit", query.limit())
                .query((row, number) -> summary(row))
                .list();
    }

    @Override
    public Optional<RunDetail> run(UUID runId) {
        return snapshot.execute(status -> jdbc.sql("select " + RUN_COLUMNS + " from engine.workflow_run where id = ?")
                .param(runId)
                .query((row, number) -> summary(row))
                .optional()
                .map(run -> new RunDetail(run, steps(runId))));
    }

    @Override
    public void retry(UUID runId) {
        transaction.executeWithoutResult(status -> {
            reopenRun(runId);
            requeueDeadStep(runId);
        });
        log.info("Run {} is to be retried", runId);
    }

    // Changing the run only while it is FAILED lets one of several retries through: the others wait
    // for its row and then no longer match. Workers never touch a DEAD step, so none can interfere.
    private void reopenRun(UUID runId) {
        int reopened = jdbc.sql("""
                update engine.workflow_run set status = ?, finished_at = null
                where id = ? and status = ?
                """)
                .params(RunStatus.RUNNING.name(), runId, RunStatus.FAILED.name())
                .update();
        if (reopened == 0) {
            throw exists(runId) ? new RunNotFailedException(runId) : new RunNotFoundException(runId);
        }
    }

    // The last error and the attempt rows stay, as the history of the run.
    private void requeueDeadStep(UUID runId) {
        int requeued = jdbc.sql("""
                update engine.step_run
                set status = ?, attempt = 0, available_at = ?, finished_at = null
                where run_id = ? and status = ?
                """)
                .params(StepStatus.READY.name(), now(), runId, StepStatus.DEAD.name())
                .update();
        if (requeued != 1) {
            throw new IllegalStateException("Failed run " + runId + " has " + requeued + " dead steps");
        }
    }

    private boolean exists(UUID runId) {
        return jdbc.sql("select exists (select 1 from engine.workflow_run where id = ?)")
                .param(runId)
                .query(Boolean.class)
                .single();
    }

    // timestamptz holds microseconds; anything finer would be rounded, possibly upwards.
    private OffsetDateTime now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }

    // The registry allows one scheduled version of a name, which need not be the latest.
    private Optional<ZoneId> dailyZone(String name) {
        return registry.all().stream()
                .filter(definition -> definition.name().equals(name))
                .flatMap(definition -> definition.schedule().stream())
                .map(Schedule::zone)
                .findFirst();
    }

    private Map<String, LocalDate> lastScheduledDates() {
        return jdbc.sql("""
                select workflow_name, max(run_key) as run_key from engine.workflow_run
                where starts_with(run_key, ?)
                group by workflow_name
                """)
                .param(DAILY_PREFIX)
                .query((row, number) -> Map.entry(row.getString("workflow_name"),
                        LocalDate.parse(row.getString("run_key").substring(DAILY_PREFIX.length()))))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private List<StepView> steps(UUID runId) {
        Map<UUID, List<AttemptView>> attempts = attempts(runId);
        return jdbc.sql("""
                select id, step_name, seq, status, attempt, available_at, last_error, output
                from engine.step_run where run_id = ?
                order by seq
                """)
                .param(runId)
                .query((row, number) -> new StepView(
                        row.getString("step_name"),
                        row.getInt("seq"),
                        StepStatus.valueOf(row.getString("status")),
                        row.getInt("attempt"),
                        instant(row, "available_at"),
                        row.getString("last_error"),
                        row.getString("output"),
                        attempts.getOrDefault(row.getObject("id", UUID.class), List.of())))
                .list();
    }

    /** By step, oldest first. Attempt numbers repeat after a retry, so time orders them. */
    private Map<UUID, List<AttemptView>> attempts(UUID runId) {
        return jdbc.sql("""
                select a.step_run_id, a.attempt, a.worker_id, a.started_at, a.finished_at, a.outcome, a.error
                from engine.step_attempt a
                join engine.step_run s on s.id = a.step_run_id
                where s.run_id = ?
                order by a.started_at, a.attempt
                """)
                .param(runId)
                .query((row, number) -> Map.entry(row.getObject("step_run_id", UUID.class), attempt(row)))
                .list()
                .stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static AttemptView attempt(ResultSet row) throws SQLException {
        return new AttemptView(
                row.getInt("attempt"),
                row.getString("worker_id"),
                instant(row, "started_at"),
                instant(row, "finished_at"),
                row.getString("outcome"),
                row.getString("error"));
    }

    private static RunSummary summary(ResultSet row) throws SQLException {
        return new RunSummary(
                row.getObject("id", UUID.class),
                row.getString("workflow_name"),
                row.getInt("workflow_version"),
                row.getString("run_key"),
                RunStatus.valueOf(row.getString("status")),
                row.getString("trace_id"),
                instant(row, "created_at"),
                instant(row, "finished_at"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }
}
