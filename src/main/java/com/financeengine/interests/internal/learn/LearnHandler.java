package com.financeengine.interests.internal.learn;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.interests.internal.activity.ActivityStore;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.transaction.support.TransactionOperations;

/** {@code interests.learn}: recomputes every strength and raises the revision. */
class LearnHandler implements EventHandler {

    private final ActivityStore store;
    private final Strengths strengths;
    private final TransactionOperations transaction;
    private final Clock clock;

    LearnHandler(ActivityStore store, Strengths strengths, TransactionOperations transaction, Clock clock) {
        this.store = store;
        this.strengths = strengths;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Override
    public String consumerName() {
        return "interests.learn";
    }

    @Override
    public String eventType() {
        return Learning.CHANGED.type();
    }

    @Override
    public int eventVersion() {
        return Learning.CHANGED.version();
    }

    // Joins the relay's transaction.
    @Override
    public void handle(Event event) {
        transaction.executeWithoutResult(status -> {
            store.lock();
            Map<String, BigDecimal> learned = strengths.now().entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().strength()));
            store.replaceStrengths(learned, clock.instant().truncatedTo(ChronoUnit.MICROS));
            store.raiseRevision();
        });
    }
}
