package com.financeengine.engine.internal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairNotOpenException;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.run.ClaimedStep;
import com.financeengine.engine.internal.run.LeaseRecovery;
import com.financeengine.engine.internal.run.LeaseTerms;
import com.financeengine.engine.internal.run.ShutdownSignal;
import com.financeengine.engine.internal.run.StepClaimer;
import com.financeengine.engine.internal.run.StepCompleter;
import com.financeengine.engine.internal.run.StepRunner;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The whole way from a dead step to a decided repair, with a made-up module and no workers. */
@DatabaseTest
@Import(RepairIT.MadeUpModule.class)
class RepairIT {

    private static final String FLOW = "test.repairable";
    private static final String PATCHED = "test.patched";

    @TestConfiguration(proxyBeanMethods = false)
    static class MadeUpModule {

        @Bean
        WorkflowDefinition repairableWorkflow() {
            StepDefinition fetch = new StepDefinition("fetch", context -> {
                throw new PermanentStepException("made-up fault");
            }, new RetryPolicy(1, Duration.ZERO, 1, Duration.ZERO), Duration.ofMinutes(1));
            return new WorkflowDefinition(FLOW, 1, List.of(fetch), Optional.empty(), true);
        }

        @Bean
        FakeStepRepair fakeStepRepair() {
            return new FakeStepRepair(FLOW);
        }
    }

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private StepRunner runner;

    @Autowired
    private StepClaimer claimer;

    @Autowired
    private StepCompleter completer;

    @Autowired
    private LeaseRecovery recovery;

    @Autowired
    private RepairStarter starter;

    @Autowired
    private Repairs repairs;

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private FakeStepRepair module;

    private UUID runId;

    @BeforeEach
    void startARunThatWillDie() {
        module.examined.clear();
        module.applied.clear();
        module.write = () -> publisher.publish(new NewEvent(PATCHED, 1, "x", "{}"));
        module.outcome = step -> new RepairOutcome.Proposed("header-a", "{\"p\":1}", ProposedBy.RULES, "{}");
        runId = launcher.start(FLOW, "a", "{\"day\":1}");
    }

    private boolean runNext() {
        return runner.runNextStep("worker-1", new LeaseTerms(Duration.ofSeconds(30), Duration.ofSeconds(5)),
                new ShutdownSignal());
    }

    /** What the relay would do, made by hand so that the test controls when. */
    private void deliverDeadSteps() {
        jdbc.sql("select * from engine.outbox where event_type = 'engine.step-dead' order by occurred_at")
                .query((row, number) -> new Event(row.getObject("id", UUID.class), row.getString("event_type"),
                        row.getInt("event_version"), row.getString("aggregate_id"), row.getString("payload"),
                        row.getString("trace_id"),
                        row.getObject("occurred_at", OffsetDateTime.class).toInstant()))
                .list()
                .forEach(starter::handle);
    }

    private void dieAndExamine() {
        runNext();
        deliverDeadSteps();
        runNext();
    }

    private Repair onlyRepair() {
        assertThat(repairs.repairs(10)).hasSize(1);
        return repairs.repairs(10).getFirst();
    }

    private String runStatus() {
        return jdbc.sql("select status from engine.workflow_run where id = ?").param(runId)
                .query(String.class).single();
    }

    private int patches() {
        return jdbc.sql("select count(*) from engine.outbox where event_type = ?").param(PATCHED)
                .query(Integer.class).single();
    }

    @Test
    void aDeadStepEndsInAProposal() {
        dieAndExamine();

        assertThat(module.examined).singleElement().satisfies(step -> {
            assertThat(step.runId()).isEqualTo(runId);
            assertThat(step.workflow()).isEqualTo(FLOW);
            assertThat(step.version()).isOne();
            assertThat(step.step()).isEqualTo("fetch");
            assertThat(step.inputJson()).isEqualTo("{\"day\":1}");
            assertThat(step.exceptionType()).isEqualTo(PermanentStepException.class.getName());
            assertThat(step.failedAt()).isNotNull();
        });
        assertThat(onlyRepair()).satisfies(repair -> {
            assertThat(repair.runId()).isEqualTo(runId);
            assertThat(repair.status()).isEqualTo(RepairStatus.PROPOSED);
            assertThat(repair.proposedBy()).isEqualTo(ProposedBy.RULES);
            assertThat(repair.evidenceJson()).isEqualTo("{}");
            assertThat(repair.decidedAt()).isNull();
        });
        assertThat(runStatus()).isEqualTo("FAILED");
    }

    @Test
    void anEventDeliveredTwiceStartsOneRepair() {
        runNext();
        deliverDeadSteps();
        deliverDeadSteps();
        runNext();

        assertThat(runNext()).isFalse();
        onlyRepair();
    }

    @Test
    void approvalAppliesOnceAndRetriesTheRun() {
        dieAndExamine();
        UUID id = onlyRepair().id();

        repairs.approve(id);

        assertThat(module.applied).containsExactly(id + " {\"p\":1}");
        assertThat(patches()).isOne();
        assertThat(runStatus()).isEqualTo("RUNNING");
        assertThat(onlyRepair().status()).isEqualTo(RepairStatus.APPLIED);
        assertThat(onlyRepair().decidedAt()).isNotNull();
        assertThatThrownBy(() -> repairs.approve(id)).isInstanceOf(RepairNotOpenException.class);
        assertThatThrownBy(() -> repairs.reject(id)).isInstanceOf(RepairNotOpenException.class);
        assertThat(patches()).isOne();
    }

    @Test
    void anApprovalThatStopsPartWayLeavesNothing() {
        dieAndExamine();
        UUID id = onlyRepair().id();
        module.write = () -> {
            publisher.publish(new NewEvent(PATCHED, 1, "x", "{}"));
            throw new IllegalStateException("stopped");
        };

        assertThatThrownBy(() -> repairs.approve(id)).hasMessage("stopped");

        assertThat(patches()).isZero();
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(onlyRepair().status()).isEqualTo(RepairStatus.PROPOSED);
    }

    @Test
    void approvalOfARunAlreadyRetriedStoresThePatchAndRetriesNothing() {
        dieAndExamine();
        jdbc.sql("update engine.workflow_run set status = 'SUCCEEDED' where id = ?").param(runId).update();

        repairs.approve(onlyRepair().id());

        assertThat(patches()).isOne();
        assertThat(runStatus()).isEqualTo("SUCCEEDED");
    }

    @Test
    void rejectionLeavesTheRunFailed() {
        dieAndExamine();

        repairs.reject(onlyRepair().id());

        assertThat(onlyRepair().status()).isEqualTo(RepairStatus.REJECTED);
        assertThat(runStatus()).isEqualTo("FAILED");
        assertThat(patches()).isZero();
    }

    @Test
    void oneProposalIsOpenForEachSignature() {
        dieAndExamine();
        launcher.start(FLOW, "b", "{}");

        dieAndExamine();

        assertThat(module.examined).hasSize(2);
        onlyRepair();
    }

    @Test
    void aRunIsRetriedAutomaticallyOnlyOnce() {
        module.outcome = step -> new RepairOutcome.RetryLater(Duration.ofHours(1));

        dieAndExamine();

        assertThat(onlyRepair().status()).isEqualTo(RepairStatus.RETRIED);
        assertThat(runStatus()).isEqualTo("RUNNING");
        assertThat(runNext()).as("not due for an hour").isFalse();
        jdbc.sql("update engine.step_run set available_at = ? where run_id = ? and status = 'READY'")
                .params(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1), runId)
                .update();
        dieAndExamine();

        assertThat(repairs.repairs(10)).extracting(Repair::status)
                .containsExactly(RepairStatus.NOT_REPAIRABLE, RepairStatus.RETRIED);
        assertThat(runStatus()).isEqualTo("FAILED");
    }

    @Test
    void aKillDuringExaminationAddsNoDuplicate() throws InterruptedException {
        runNext();
        deliverDeadSteps();
        // A worker that examined and then was gone: it recorded nothing.
        ClaimedStep lost = claimer.claim("lost", Duration.ofMillis(1)).orElseThrow();
        assertThat(repairs.repairs(10)).isEmpty();
        Thread.sleep(20);
        assertThat(recovery.recoverExpired()).isOne();

        runNext();

        assertThat(completer.complete(lost, new StepResult("{}", List.of(), () -> {
            throw new AssertionError("a lost claim must write nothing");
        }))).isFalse();
        onlyRepair();
    }

    @Test
    void aRepairThatFailsIsNotRepaired() {
        module.outcome = step -> {
            throw new PermanentStepException("broken repair");
        };
        dieAndExamine();

        deliverDeadSteps();

        assertThat(runNext()).isFalse();
        assertThat(repairs.repairs(10)).isEmpty();
    }
}
