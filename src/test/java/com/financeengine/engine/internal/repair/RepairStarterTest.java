package com.financeengine.engine.internal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.WorkflowLauncher;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RepairStarterTest {

    private final UUID runId = UUID.randomUUID();
    private final Event event = new Event(UUID.randomUUID(), "engine.step-dead", 1, runId.toString(),
            "{\"runId\":\"" + runId + "\",\"stepName\":\"fetch\"}", "trace", Instant.EPOCH);

    private final RepairStore store = mock(RepairStore.class);
    private final StepRepairs repairs = mock(StepRepairs.class);
    private final WorkflowLauncher launcher = mock(WorkflowLauncher.class);
    private final RepairStarter starter = new RepairStarter(store, repairs, launcher);

    @Test
    void listensForDeadSteps() {
        assertThat(starter.consumerName()).isEqualTo("engine.repair-starter");
        assertThat(starter.eventType()).isEqualTo("engine.step-dead");
        assertThat(starter.eventVersion()).isOne();
    }

    @Test
    void startsOneRepairRunForTheEvent() {
        when(store.workflowOf(runId)).thenReturn(Optional.of("test.public"));
        when(repairs.of("test.public")).thenReturn(Optional.of(new FakeStepRepair("test.public")));

        starter.handle(event);

        verify(launcher).start("engine.repair", event.id().toString(), event.payloadJson());
    }

    @Test
    void aWorkflowWithoutARepairIsLeftAlone() {
        when(store.workflowOf(runId)).thenReturn(Optional.of("engine.repair"));

        starter.handle(event);

        verifyNoInteractions(launcher);
    }
}
