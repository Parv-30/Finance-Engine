package com.financeengine.filings.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * An accepted annual statement.
 *
 * @param audited null if the source does not say
 * @param rupees money scaled to rupees, other figures as reported; an absent item is unknown
 */
public record Statement(UUID id, LocalDate periodEnd, Basis basis, int revision, Boolean audited, String currency,
        boolean acceptedByOwner, LocalDate knownFrom, Map<Item, BigDecimal> rupees) {
}
