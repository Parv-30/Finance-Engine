package com.financeengine.engine.internal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepRepair;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Starts a context holding only the two registries and the beans, so no database is needed. */
class StepRepairsTest {

    private final ApplicationContextRunner application =
            new ApplicationContextRunner().withUserConfiguration(WorkflowRegistry.class, StepRepairs.class);

    private static WorkflowDefinition workflow(String name, boolean repairable) {
        StepDefinition step = new StepDefinition("fetch",
                context -> new StepResult("{}", List.of(), () -> { }),
                new RetryPolicy(1, Duration.ZERO, 1, Duration.ZERO), Duration.ofMinutes(1));
        return new WorkflowDefinition(name, 1, List.of(step), Optional.empty(), repairable);
    }

    private static StepRepair repair(String workflow) {
        return new FakeStepRepair(workflow);
    }

    @Test
    void findsTheRepairOfAWorkflow() {
        StepRepair repair = repair("test.public");

        application.withBean(WorkflowDefinition.class, () -> workflow("test.public", true))
                .withBean(StepRepair.class, () -> repair)
                .run(context -> {
                    StepRepairs repairs = context.getBean(StepRepairs.class);
                    assertThat(repairs.of("test.public")).containsSame(repair);
                    assertThat(repairs.of("test.other")).isEmpty();
                });
    }

    @Test
    void aRepairOfAWorkflowThatDoesNotAllowItStopsStartup() {
        application.withBean(WorkflowDefinition.class, () -> workflow("test.private", false))
                .withBean(StepRepair.class, () -> repair("test.private"))
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseMessage("Workflow test.private does not allow repair"));
    }

    @Test
    void aRepairOfAWorkflowThatIsNotRegisteredStopsStartup() {
        application.withBean(StepRepair.class, () -> repair("test.missing"))
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseMessage("Workflow test.missing does not allow repair"));
    }

    @Test
    void twoRepairsOfOneWorkflowStopStartup() {
        application.withBean(WorkflowDefinition.class, () -> workflow("test.public", true))
                .withBean("first", StepRepair.class, () -> repair("test.public"))
                .withBean("second", StepRepair.class, () -> repair("test.public"))
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseMessage("Workflow test.public has two repairs"));
    }

    @Test
    void theRepairWorkflowItselfIsNotRepairable() {
        application.withUserConfiguration(RepairWorkflow.class)
                .withBean(RepairStore.class, () -> mock(RepairStore.class))
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(StepRepair.class, () -> repair(RepairWorkflow.NAME))
                .run(context -> assertThat(context).getFailure()
                        .hasRootCauseMessage("Workflow engine.repair does not allow repair"));
    }
}
