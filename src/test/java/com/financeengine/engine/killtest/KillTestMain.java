package com.financeengine.engine.killtest;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.support.ChildMain;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The application with one more workflow, started once: a step that writes a row and publishes an
 * event. Nothing here is a component, so no other application sees it.
 */
final class KillTestMain {

    static final String HANDLER_WAITING = "killtest: the first attempt's handler is waiting";
    static final String WRITES_RAN = "killtest: the first attempt's writes ran";

    private static final String FLOW = "test.kill-flow";

    private KillTestMain() {
    }

    public static void main(String[] args) throws SQLException {
        ApplicationContextInitializer<GenericApplicationContext> workflow = context -> context.registerBean(
                "killTestWorkflow", WorkflowDefinition.class, () -> workflow(context));
        ChildMain.run(args, workflow)
                .getBean(WorkflowLauncher.class)
                .start(FLOW, "only", "{}");
    }

    private static WorkflowDefinition workflow(GenericApplicationContext context) {
        RetryPolicy retry = new RetryPolicy(3, Duration.ZERO, 1, Duration.ZERO);
        StepDefinition step = new StepDefinition(
                "write", claim -> execute(context, claim), retry, Duration.ofMinutes(2));
        return new WorkflowDefinition(FLOW, 1, List.of(step), Optional.empty(), false);
    }

    // Only the first attempt waits, so that the one after a restart runs straight through.
    private static StepResult execute(GenericApplicationContext context, StepContext claim)
            throws InterruptedException {
        boolean first = claim.attempt() == 1;
        if (first) {
            System.out.println(HANDLER_WAITING);
            ChildMain.awaitRelease();
        }
        Runnable writes = () -> {
            context.getBean(JdbcClient.class)
                    .sql("insert into engine.killtest_row (run_id, attempt) values (?, ?)")
                    .params(claim.runId(), claim.attempt())
                    .update();
            if (first) {
                System.out.println(WRITES_RAN);
            }
        };
        NewEvent event = new NewEvent("test.row-written", 1, claim.runId().toString(), "{}");
        return new StepResult("{}", List.of(event), writes);
    }
}
