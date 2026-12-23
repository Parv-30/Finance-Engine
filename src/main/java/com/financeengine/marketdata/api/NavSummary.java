package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.Optional;

/**
 * @param coveredThrough the last date for which a history range has been loaded
 * @param heldRows the held rows the owner has not decided on
 */
public record NavSummary(Optional<LocalDate> coveredThrough, Optional<LocalDate> latestNavDate,
        long schemes, long navRows, long heldRows) {
}
