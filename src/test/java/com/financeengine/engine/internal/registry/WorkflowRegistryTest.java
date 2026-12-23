package com.financeengine.engine.internal.registry;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.WorkflowDefinition;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Starts a context holding only the registry and the definitions, so no database is needed. */
class WorkflowRegistryTest {

    private final ApplicationContextRunner application =
            new ApplicationContextRunner().withUserConfiguration(WorkflowRegistry.class);

    @Test
    void startsWithNoWorkflows() {
        application.run(context -> assertThat(context.getBean(WorkflowRegistry.class).all()).isEmpty());
    }

    @Test
    void findsAVersionAndTheLatestOne() {
        WorkflowDefinition second = workflow("test.flow", 2, "a");
        WorkflowDefinition first = workflow("test.flow", 1, "a");

        withDefinitions(second, first).run(context -> {
            WorkflowRegistry registry = context.getBean(WorkflowRegistry.class);

            assertThat(registry.all()).containsExactlyInAnyOrder(first, second);
            assertThat(registry.find("test.flow", 1)).containsSame(first);
            assertThat(registry.find("test.flow", 3)).isEmpty();
            assertThat(registry.latest("test.flow")).containsSame(second);
            assertThat(registry.latest("test.other")).isEmpty();
        });
    }

    @Test
    void acceptsOneScheduledVersionBesideAnUnscheduledOne() {
        withDefinitions(scheduled("test.flow", 1), workflow("test.flow", 2, "a"), scheduled("test.other", 1))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void rejectsTheSameNameAndVersionTwice() {
        assertStartupFails("test.flow version 1 is defined twice",
                workflow("test.flow", 1, "a"), workflow("test.flow", 1, "b"));
    }

    @Test
    void rejectsAWorkflowWithNoSteps() {
        assertStartupFails("test.flow version 1 has no steps", workflow("test.flow", 1));
    }

    @Test
    void rejectsARepeatedStepName() {
        assertStartupFails("test.flow version 1 has two steps named a", workflow("test.flow", 1, "a", "b", "a"));
    }

    @Test
    void rejectsTwoScheduledVersionsOfOneName() {
        assertStartupFails("test.flow has more than one scheduled version",
                scheduled("test.flow", 1), scheduled("test.flow", 2));
    }

    private void assertStartupFails(String message, WorkflowDefinition... definitions) {
        withDefinitions(definitions).run(context -> assertThat(context).getFailure()
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(message));
    }

    private ApplicationContextRunner withDefinitions(WorkflowDefinition... definitions) {
        ApplicationContextRunner runner = application;
        for (int i = 0; i < definitions.length; i++) {
            WorkflowDefinition definition = definitions[i];
            runner = runner.withBean("workflow" + i, WorkflowDefinition.class, () -> definition);
        }
        return runner;
    }

    private static WorkflowDefinition workflow(String name, int version, String... stepNames) {
        return new WorkflowDefinition(name, version, steps(stepNames), Optional.empty(), false);
    }

    private static WorkflowDefinition scheduled(String name, int version) {
        Schedule daily = new Schedule(ZoneOffset.UTC, () -> true);
        return new WorkflowDefinition(name, version, steps("a"), Optional.of(daily), false);
    }

    private static List<StepDefinition> steps(String... names) {
        RetryPolicy once = new RetryPolicy(1, Duration.ZERO, 1, Duration.ZERO);
        return Stream.of(names)
                .map(name -> new StepDefinition(name, context -> null, once, Duration.ofSeconds(1)))
                .toList();
    }
}
