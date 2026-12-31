package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairNotFoundException;
import com.financeengine.engine.api.RepairNotOpenException;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.internal.run.Timestamps;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The owner's decisions. Each is all or nothing. */
@Component
class JdbcRepairs implements Repairs {

    private static final Logger log = LoggerFactory.getLogger(JdbcRepairs.class);

    private final RepairStore store;
    private final StepRepairs stepRepairs;
    private final TransactionTemplate transaction;
    private final Clock clock;

    JdbcRepairs(RepairStore store, StepRepairs stepRepairs, PlatformTransactionManager transactionManager,
            Clock clock) {
        this.store = store;
        this.stepRepairs = stepRepairs;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public List<Repair> repairs(int limit) {
        return store.newest(limit);
    }

    @Override
    public void approve(UUID id) {
        transaction.executeWithoutResult(status -> {
            Instant now = Timestamps.now(clock);
            UUID runId = lockRunOf(id);
            RepairStore.Decided decided = decide(id, RepairStatus.APPLIED, now);
            stepRepairs.of(decided.workflow())
                    .orElseThrow(() -> new IllegalStateException(
                            "No repair is registered for " + decided.workflow()))
                    .apply(id, decided.patchJson())
                    .run();
            // Changes nothing if the run was already retried or fixed. A statement must follow the
            // patch's writes: it fails if they left the transaction aborted.
            store.retry(runId, now);
        });
        log.info("Repair {} was approved", id);
    }

    @Override
    public void reject(UUID id) {
        transaction.executeWithoutResult(status -> {
            lockRunOf(id);
            decide(id, RepairStatus.REJECTED, Timestamps.now(clock));
        });
        log.info("Repair {} was rejected", id);
    }

    private UUID lockRunOf(UUID repairId) {
        UUID runId = store.runOf(repairId).orElseThrow(() -> new RepairNotFoundException(repairId));
        store.lockRun(runId);
        return runId;
    }

    private RepairStore.Decided decide(UUID repairId, RepairStatus decision, Instant at) {
        return store.decide(repairId, decision, at).orElseThrow(() -> new RepairNotOpenException(repairId));
    }
}
