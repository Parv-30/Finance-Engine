package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.HeldRow;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class JdbcHeldReview implements HeldReview {

    private static final String EVENT = "marketdata.nav-corrected";
    private static final Set<String> CORRECTABLE = Set.of(HoldReason.DIFFERS_FROM_STORED.text(),
            HoldReason.CONFLICTING_PRICES.text(), HoldReason.PRICE_JUMP.text());
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NavTables tables;
    private final TransactionTemplate transaction;
    private final EventPublisher events;
    private final Clock clock;

    JdbcHeldReview(JdbcTemplate jdbc, PlatformTransactionManager transactions, EventPublisher events, Clock clock) {
        this.tables = new NavTables(jdbc);
        this.transaction = new TransactionTemplate(transactions);
        this.events = events;
        this.clock = clock;
    }

    @Override
    public List<HeldRow> rows(int limit) {
        return tables.heldEntries(limit).stream()
                .map(entry -> new HeldRow(entry.id(), entry.reason(), entry.fileSha256(), entry.lineNumber(),
                        entry.rawLine(), entry.heldAt(), entry.resolution(),
                        entry.resolution() != Resolution.ACCEPTED && price(entry).isPresent()))
                .toList();
    }

    @Override
    public void accept(long id) {
        decide(() -> store(id));
    }

    @Override
    public void reject(long id) {
        decide(() -> {
            HeldEntry entry = entry(id);
            if (entry.resolution() != null) {
                throw new HeldRowNotAllowedException("The row is already decided");
            }
            tables.resolve(id, Resolution.REJECTED, clock.instant());
        });
    }

    // The lock makes decisions and loads take turns, so each one reads what the last one left.
    private void decide(Runnable decision) {
        transaction.executeWithoutResult(status -> {
            tables.lockHeld();
            decision.run();
        });
    }

    private void store(long id) {
        HeldEntry entry = entry(id);
        if (entry.resolution() == Resolution.ACCEPTED) {
            throw new HeldRowNotAllowedException("The row is already accepted");
        }
        NavRow row = price(entry).orElseThrow(() -> new HeldRowNotAllowedException(
                "Only a price above zero that differs from the stored one, is in a conflict or moved too far "
                        + "can be accepted"));
        NavKey key = NavKey.of(row);
        BigDecimal stored = tables.storedNavs(Set.of(key)).get(key);
        Instant now = clock.instant();
        if (stored == null || stored.compareTo(row.nav()) != 0) {
            if (stored == null) {
                tables.addMissingScheme(row);
                tables.addNavs(List.of(row), entry.fileSha256());
            } else {
                tables.replaceNav(row, entry.fileSha256());
            }
            tables.addChange(key, stored, row.nav(), id, now);
            events.publish(corrected(key, stored, row.nav()));
        }
        tables.resolve(id, Resolution.ACCEPTED, now);
        tables.rejectOpenConflicts(key, now);
    }

    private HeldEntry entry(long id) {
        return tables.heldEntry(id).orElseThrow(() -> new HeldRowNotFoundException(id));
    }

    /** The row read again with its file's layout, if it is of a kind that can set a price. */
    private static Optional<NavRow> price(HeldEntry entry) {
        if (!CORRECTABLE.contains(entry.reason())) {
            return Optional.empty();
        }
        return NavParser.row(entry.layout(), entry.lineNumber(), entry.rawLine())
                .filter(row -> row.nav().signum() > 0);
    }

    private static NewEvent corrected(NavKey key, BigDecimal oldNav, BigDecimal newNav) {
        var payload = new NavCorrected(key.schemeCode(), key.date(),
                oldNav == null ? null : oldNav.toPlainString(), newNav.toPlainString());
        return new NewEvent(EVENT, 1, Integer.toString(key.schemeCode()), JSON.writeValueAsString(payload));
    }

    /** The payload of {@code marketdata.nav-corrected}, version 1. The prices are exact strings. */
    private record NavCorrected(int schemeCode, LocalDate navDate, String oldNav, String newNav) {
    }
}
