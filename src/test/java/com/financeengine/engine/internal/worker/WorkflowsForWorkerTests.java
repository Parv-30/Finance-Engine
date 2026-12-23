package com.financeengine.engine.internal.worker;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** One workflow of one step, whose work each test chooses. */
@TestConfiguration(proxyBeanMethods = false)
class WorkflowsForWorkerTests {

    static final String FLOW = "test.worker-flow";

    static final class Behaviour implements StepHandler {

        volatile StepHandler next;

        void succeed() {
            next = context -> new StepResult("{}", List.of(), () -> { });
        }

        @Override
        public StepResult execute(StepContext context) throws Exception {
            return next.execute(context);
        }
    }

    @Bean
    Behaviour behaviour() {
        return new Behaviour();
    }

    @Bean
    WorkflowDefinition workerFlow(Behaviour behaviour) {
        RetryPolicy retry = new RetryPolicy(3, Duration.ZERO, 1, Duration.ZERO);
        return new WorkflowDefinition(FLOW, 1,
                List.of(new StepDefinition("only", behaviour, retry, Duration.ofMinutes(1))), Optional.empty(), false);
    }
}
