package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.WorkflowLauncher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Starts a job's next run. The run key makes a repeated event start nothing more. */
class NavJobAdvancedHandler implements EventHandler {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JobTables tables;
    private final WorkflowLauncher launcher;
    private final TransactionTemplate transaction;

    NavJobAdvancedHandler(JobTables tables, WorkflowLauncher launcher, PlatformTransactionManager transactions) {
        this.tables = tables;
        this.launcher = launcher;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public String consumerName() {
        return "marketdata.nav-job";
    }

    @Override
    public String eventType() {
        return NavReloadWorkflow.ADVANCED;
    }

    @Override
    public int eventVersion() {
        return 1;
    }

    // Joins the relay's transaction. The lock makes a cancel wait, or be seen.
    @Override
    public void handle(Event event) {
        JobStep next = JSON.readValue(event.payloadJson(), JobStep.class);
        transaction.executeWithoutResult(status -> {
            if (tables.lock(next.jobId()).filter(job -> NavReloadWorkflow.isAt(job, next)).isPresent()) {
                launcher.start(NavReloadWorkflow.NAME, next.runKey(), JSON.writeValueAsString(next));
            }
        });
    }
}
