package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.HeldPrice;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.Resolution;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.transaction.support.TransactionOperations;

final class JdbcPriceReview implements PriceReview {

    private final PriceStore store;
    private final TransactionOperations transaction;
    private final Clock clock;

    JdbcPriceReview(PriceStore store, TransactionOperations transaction, Clock clock) {
        this.store = store;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Override
    public List<HeldPrice> rows(int limit) {
        return store.heldEntries(limit).stream()
                .map(entry -> new HeldPrice(entry.id(), entry.reason(), entry.fileSha256(), entry.fileName(),
                        entry.lineNumber(), entry.rawLine(), entry.heldAt(), entry.resolution(),
                        entry.isAcceptable()))
                .toList();
    }

    @Override
    public void accept(long id) {
        decide(() -> apply(id));
    }

    @Override
    public void reject(long id) {
        decide(() -> {
            if (entry(id).resolution() != null) {
                throw new HeldRowNotAllowedException("The row is already decided");
            }
            store.resolve(id, Resolution.REJECTED, clock.instant());
        });
    }

    // The lock makes decisions and imports take turns, so each one reads what the last one left.
    private void decide(Runnable decision) {
        transaction.executeWithoutResult(status -> {
            store.lockHeld();
            decision.run();
        });
    }

    private void apply(long id) {
        HeldEntry entry = entry(id);
        if (!entry.isAcceptable()) {
            throw new HeldRowNotAllowedException(entry.resolution() == Resolution.ACCEPTED
                    ? "The row is already accepted"
                    : "The line has no usable price");
        }
        PriceRow row = entry.price();
        StoredPrice old = store.stored(row.isin(), row.date()).orElse(null);
        Instant now = clock.instant();
        if (old == null) {
            store.addPrice(row, entry.fileSha256(), now);
            store.addChange(row, null, id, now);
        } else if (old.close().compareTo(row.close()) != 0) {
            store.replacePrice(row, entry.fileSha256(), now);
            store.addChange(row, old, id, now);
        }
        store.resolve(id, Resolution.ACCEPTED, now);
        store.rejectOpenConflicts(row.isin(), row.date(), now);
    }

    private HeldEntry entry(long id) {
        return store.heldEntry(id).orElseThrow(() -> new HeldRowNotFoundException(id));
    }
}
