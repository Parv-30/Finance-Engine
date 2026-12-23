package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.UnknownWorkflowException;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import com.financeengine.platform.trace.TraceContext;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Creates a run together with its first step, once per workflow name and run key. */
@Component
class JdbcWorkflowLauncher implements WorkflowLauncher {

    private static final Logger log = LoggerFactory.getLogger(JdbcWorkflowLauncher.class);

    private final WorkflowRegistry registry;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    JdbcWorkflowLauncher(WorkflowRegistry registry, JdbcClient jdbc,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.registry = registry;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public UUID start(String workflowName, String runKey, String inputJson) {
        WorkflowDefinition definition = registry.latest(workflowName)
                .orElseThrow(() -> new UnknownWorkflowException(workflowName));
        String traceId = TraceContext.currentId().orElseGet(TraceContext::newId);
        return transaction.execute(status -> startOnce(definition, runKey, inputJson, traceId));
    }

    private UUID startOnce(WorkflowDefinition definition, String runKey, String inputJson, String traceId) {
        UUID runId = UUID.randomUUID();
        Instant now = Timestamps.now(clock);
        // A conflicting insert that is still open is waited for, so the row is there to be read.
        int inserted = jdbc.sql("""
                insert into engine.workflow_run
                    (id, workflow_name, workflow_version, run_key, status, input, trace_id, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (workflow_name, run_key) do nothing
                """)
                .params(runId, definition.name(), definition.version(), runKey, RunStatus.RUNNING.name(),
                        inputJson, traceId, column(now))
                .update();
        if (inserted == 0) {
            return existingRun(definition.name(), runKey);
        }
        StepRows.insertReady(jdbc, runId, definition.steps().getFirst().name(), 1, inputJson, now);
        log.info("Started run {} of {}", runId, definition.name());
        return runId;
    }

    private UUID existingRun(String workflowName, String runKey) {
        return jdbc.sql("select id from engine.workflow_run where workflow_name = ? and run_key = ?")
                .params(workflowName, runKey)
                .query(UUID.class)
                .single();
    }
}
