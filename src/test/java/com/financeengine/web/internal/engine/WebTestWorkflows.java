package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Made-up workflows for the tests of the engine's HTTP interface. */
@TestConfiguration(proxyBeanMethods = false)
class WebTestWorkflows {

    static final String FLOW = "test.web-flow";
    static final String DAILY = "test.web-daily";

    /** While set, the step of {@link #FLOW} fails for good. */
    static final AtomicBoolean BROKEN = new AtomicBoolean();

    @Bean
    WorkflowDefinition webFlow() {
        StepHandler handler = context -> {
            if (BROKEN.get()) {
                throw new PermanentStepException("made-up failure");
            }
            return new StepResult("{\"inserted\":3}", List.of(), () -> { });
        };
        return new WorkflowDefinition(FLOW, 1, List.of(step(handler)), Optional.empty(), false);
    }

    /** Scheduled, but never ready. */
    @Bean
    WorkflowDefinition webDaily() {
        var schedule = Optional.of(new Schedule(ZoneId.of("Asia/Kolkata"), () -> false));
        StepHandler handler = context -> new StepResult("{}", List.of(), () -> { });
        return new WorkflowDefinition(DAILY, 1, List.of(step(handler)), schedule, false);
    }

    private static StepDefinition step(StepHandler handler) {
        return new StepDefinition("load", handler,
                new RetryPolicy(1, Duration.ZERO, 1.0, Duration.ZERO), Duration.ofSeconds(5));
    }
}
