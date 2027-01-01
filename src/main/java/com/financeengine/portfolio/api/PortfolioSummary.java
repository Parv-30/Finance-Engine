package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Each fund with an entry, by scheme code, and all of them together. */
public record PortfolioSummary(List<FundSummary> funds, Figures total, Unconfirmed unconfirmed) {

    /** SIP payments counted as invested that the owner has neither confirmed nor marked failed. */
    public record Unconfirmed(BigDecimal amount, List<UUID> ids) {

        public int count() {
            return ids.size();
        }
    }

    /** With nothing waiting to be confirmed. */
    public PortfolioSummary(List<FundSummary> funds, Figures total) {
        this(funds, total, new Unconfirmed(BigDecimal.ZERO, List.of()));
    }
}
