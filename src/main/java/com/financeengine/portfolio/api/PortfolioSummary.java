package com.financeengine.portfolio.api;

import java.util.List;

/** Each fund with an entry, by scheme code, and all of them together. */
public record PortfolioSummary(List<FundSummary> funds, Figures total) {
}
