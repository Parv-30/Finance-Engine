package com.financeengine.portfolio.api;

import java.time.Instant;
import java.util.Map;

/**
 * One step in the history of a SIP or a transaction.
 *
 * @param automatic true if the application made it, as when it works out units from a price
 * @param before the entry's fields as they were, by name and as text; null for one just created
 * @param after the fields as they became; null for one deleted
 */
public record EntryChange(Instant changedAt, ChangeAction action, boolean automatic, Map<String, String> before,
        Map<String, String> after) {
}
