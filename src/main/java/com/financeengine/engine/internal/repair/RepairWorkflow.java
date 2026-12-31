package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.WorkflowDefinition;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code engine.repair}, which is itself never repaired. */
@Configuration(proxyBeanMethods = false)
class RepairWorkflow {

    static final String NAME = "engine.repair";

    private static final RetryPolicy RETRY =
            new RetryPolicy(3, Duration.ofMinutes(1), 3.0, Duration.ofMinutes(10));
    // An examination may ask the model more than once.
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    @Bean
    WorkflowDefinition repairWorkflowDefinition(RepairStore store, ObjectProvider<StepRepairs> repairs,
            Clock clock) {
        StepDefinition examine = new StepDefinition("examine",
                new ExamineStep(store, repairs::getObject, clock), RETRY, TIMEOUT);
        return new WorkflowDefinition(NAME, 1, List.of(examine), Optional.empty(), false);
    }
}
