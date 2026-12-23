package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A recorded action. The numbers are those of {@link NewCorporateAction}.
 *
 * @param cancelledAt null while the action is in force
 */
public record CorporateAction(long id, String isin, LocalDate exDate, ActionKind kind, BigDecimal ratioFrom,
        BigDecimal ratioTo, String newIsin, BigDecimal factor, String sourceUrl, Instant recordedAt,
        Instant cancelledAt) {
}
