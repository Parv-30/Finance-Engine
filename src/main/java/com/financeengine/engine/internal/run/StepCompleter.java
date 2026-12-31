package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.Timestamps.column;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.StepStatus;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Records how a claimed step ended. Each method first changes the step where it is still
 * {@code RUNNING} under the claim's token; that locks the row until commit. If it matches nothing,
 * the lease is lost, nothing is applied and the answer is false.
 *
 * <p>Logs name the step and the exception type only, as messages may hold data.
 */
@Component
public class StepCompleter {

    private static final Logger log = LoggerFactory.getLogger(StepCompleter.class);

    private static final String SUCCEEDED = "SUCCEEDED";
    private static final String FAILED = "FAILED";
    private static final String TIMED_OUT = "TIMED_OUT";
    private static final String LEASE_EXPIRED = "LEASE_EXPIRED";

    private final WorkflowRegistry registry;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public StepCompleter(WorkflowRegistry registry, JdbcClient jdbc,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.registry = registry;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Applies the writes and events and moves the run on, all or nothing. If this throws, nothing
     * was applied, unless the commit itself went unanswered; passing the exception to
     * {@link #fail} is right either way.
     */
    public boolean complete(ClaimedStep step, StepResult result) {
        boolean completed = transaction.execute(status -> {
            Instant now = Timestamps.now(clock);
            if (!markSucceeded(step, result.outputJson(), now)) {
                return false;
            }
            finishAttempt(step, SUCCEEDED, null, now);
            result.writes().run();
            result.events().forEach(event -> insertEvent(event, step.traceId(), now));
            // A statement must follow the writes: it fails if they left the transaction aborted,
            // where a commit alone could quietly roll back.
            advance(step, result.outputJson(), now);
            return true;
        });
        if (completed) {
            log.info("Step {} of run {} succeeded", step.stepName(), step.runId());
        } else {
            logLostLease(step);
        }
        return completed;
    }

    /** Defers, retries or kills the step, according to what was thrown. */
    public boolean fail(ClaimedStep step, Throwable failure) {
        return inOwnTransaction(step, () -> failure instanceof StepDeferredException deferred
                ? defer(step, deferred)
                : retryOrKill(step, FAILED, StoredError.of(failure.toString()),
                        failure instanceof PermanentStepException, failure.getClass().getName(),
                        failure.getClass().getName()));
    }

    /** Retries or kills a step whose handler ran over its timeout. */
    public boolean timeOut(ClaimedStep step, Duration timeout) {
        String error = "Timed out after " + timeout;
        return inOwnTransaction(step, () -> retryOrKill(step, TIMED_OUT, error, false,
                TimeoutException.class.getName(), error));
    }

    /**
     * Makes a step whose lease ran out due again at once, or kills it. Runs in the caller's
     * transaction, which must hold the row and have seen that the lease expired.
     */
    boolean expire(ClaimedStep step) {
        Optional<StepDefinition> definition = StepDefinitions.find(registry, step);
        String error = definition.isPresent()
                ? "Lease expired before an outcome was recorded"
                : StepDefinitions.notRegistered(step);
        // Nothing was thrown, so there is no exception type to keep.
        return end(step, LEASE_EXPIRED, error, isDead(step, definition, false), Duration.ZERO, "", error);
    }

    private boolean inOwnTransaction(ClaimedStep step, BooleanSupplier outcome) {
        boolean recorded = transaction.execute(status -> outcome.getAsBoolean());
        if (!recorded) {
            logLostLease(step);
        }
        return recorded;
    }

    private boolean defer(ClaimedStep step, StepDeferredException deferred) {
        Instant due = Timestamps.now(clock).plus(Delays.deferral(deferred.delay()));
        // The claim is undone: it must not count as an attempt, however often this repeats.
        if (!release(step, StepStatus.READY, step.attempt() - 1, due,
                StoredError.of(deferred.getMessage()), null, null)) {
            return false;
        }
        jdbc.sql("delete from engine.step_attempt where lease_token = ?")
                .param(step.leaseToken())
                .update();
        log.info("Step {} of run {} deferred until {}", step.stepName(), step.runId(), due);
        return true;
    }

    private boolean retryOrKill(ClaimedStep step, String outcome, String error, boolean permanent,
            String exceptionType, String cause) {
        Optional<StepDefinition> definition = StepDefinitions.find(registry, step);
        boolean dead = isDead(step, definition, permanent);
        Duration wait = dead ? Duration.ZERO : Delays.backoff(definition.get().retry(), step.attempt());
        return end(step, outcome, error, dead, wait, exceptionType, cause);
    }

    private static boolean isDead(ClaimedStep step, Optional<StepDefinition> definition, boolean permanent) {
        return permanent
                || definition.isEmpty()
                || step.attempt() >= definition.get().retry().maxAttempts();
    }

    private boolean end(ClaimedStep step, String outcome, String error, boolean dead, Duration wait,
            String exceptionType, String cause) {
        Instant now = Timestamps.now(clock);
        if (!release(step, dead ? StepStatus.DEAD : StepStatus.READY, step.attempt(), now.plus(wait), error,
                exceptionType, dead ? now : null)) {
            return false;
        }
        finishAttempt(step, outcome, error, now);
        if (dead) {
            finishRun(step.runId(), RunStatus.FAILED, now);
            // In this transaction, so a step is never dead without its event, nor the reverse.
            insertEvent(new StepDied(step.runId(), step.stepName()).event(), step.traceId(), now);
        }
        log.warn("Step {} of run {} ended {} ({}), now {}", step.stepName(), step.runId(), outcome, cause,
                dead ? StepStatus.DEAD : StepStatus.READY);
        return true;
    }

    private boolean markSucceeded(ClaimedStep step, String output, Instant now) {
        return jdbc.sql("""
                update engine.step_run
                set status = ?, output = ?, finished_at = ?, last_error = null,
                    lease_owner = null, lease_token = null, lease_expires_at = null
                where id = ? and status = ? and lease_token = ?
                """)
                .params(StepStatus.SUCCEEDED.name(), output, column(now),
                        step.stepRunId(), StepStatus.RUNNING.name(), step.leaseToken())
                .update() == 1;
    }

    private boolean release(ClaimedStep step, StepStatus status, int attempt, Instant availableAt,
            String error, String exceptionType, Instant finishedAt) {
        return jdbc.sql("""
                update engine.step_run
                set status = ?, attempt = ?, available_at = ?, last_error = ?, exception_type = ?, finished_at = ?,
                    lease_owner = null, lease_token = null, lease_expires_at = null
                where id = ? and status = ? and lease_token = ?
                """)
                .params(status.name(), attempt, column(availableAt), error, exceptionType,
                        finishedAt == null ? null : column(finishedAt),
                        step.stepRunId(), StepStatus.RUNNING.name(), step.leaseToken())
                .update() == 1;
    }

    private void finishAttempt(ClaimedStep step, String outcome, String error, Instant now) {
        jdbc.sql("""
                update engine.step_attempt set finished_at = ?, outcome = ?, error = ?
                where lease_token = ?
                """)
                .params(column(now), outcome, error, step.leaseToken())
                .update();
    }

    private void insertEvent(NewEvent event, String traceId, Instant now) {
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts)
                values (?, ?, ?, ?, ?, ?, ?, ?, 0)
                """)
                .params(UUID.randomUUID(), event.type(), event.version(), event.aggregateId(),
                        event.payloadJson(), traceId, column(now), column(now))
                .update();
    }

    private void advance(ClaimedStep step, String output, Instant now) {
        StepDefinitions.after(registry, step).ifPresentOrElse(
                next -> StepRows.insertReady(jdbc, step.runId(), next.name(), step.seq() + 1, output, now),
                () -> finishRun(step.runId(), RunStatus.SUCCEEDED, now));
    }

    private void finishRun(UUID runId, RunStatus status, Instant now) {
        jdbc.sql("update engine.workflow_run set status = ?, finished_at = ? where id = ?")
                .params(status.name(), column(now), runId)
                .update();
    }

    private static void logLostLease(ClaimedStep step) {
        log.warn("Step {} of run {} is no longer leased to this claim; its outcome is dropped",
                step.stepName(), step.runId());
    }
}
