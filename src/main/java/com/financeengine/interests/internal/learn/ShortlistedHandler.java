package com.financeengine.interests.internal.learn;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.EventPublisher;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.internal.activity.Activity;
import com.financeengine.interests.internal.activity.ActivityStore;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.Shortlists;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionOperations;

/** {@code interests.shortlisted}: notes the companies that passed a saved shortlist. */
class ShortlistedHandler implements EventHandler {

    private final ActivityStore store;
    private final Shortlists shortlists;
    private final EventPublisher events;
    private final TransactionOperations transaction;

    ShortlistedHandler(ActivityStore store, Shortlists shortlists, EventPublisher events,
            TransactionOperations transaction) {
        this.store = store;
        this.shortlists = shortlists;
        this.events = events;
        this.transaction = transaction;
    }

    @Override
    public String consumerName() {
        return "interests.shortlisted";
    }

    @Override
    public String eventType() {
        return "research.shortlist-saved";
    }

    @Override
    public int eventVersion() {
        return 1;
    }

    // Joins the relay's transaction.
    @Override
    public void handle(Event event) {
        transaction.executeWithoutResult(status -> {
            Optional<Instant> resetAt = store.lock();
            if (resetAt.filter(event.occurredAt()::isBefore).isPresent()) {
                return;
            }
            shortlists.shortlist(UUID.fromString(event.aggregateId()))
                    .filter(shortlist -> add(shortlist, event))
                    .ifPresent(shortlist -> events.publish(Learning.CHANGED));
        });
    }

    /** True if any row is new. */
    private boolean add(SavedShortlist shortlist, Event event) {
        Instant at = event.occurredAt();
        return shortlist.result().passed().stream()
                .map(entry -> new ItemRef(ItemType.COMPANY, entry.companyId().toString()))
                .filter(item -> store.add(Activity.shortlisted(item, at, Learning.day(at), event.id())))
                .count() > 0;
    }
}
