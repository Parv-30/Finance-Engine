package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param navDate the date of the price the value uses; null if the fund has none
 * @param shortSells the sells of more units than the fund held on their date, as a corrected price
 *     can leave them; oldest first
 */
public record FundSummary(int schemeCode, BigDecimal units, LocalDate navDate, Figures figures,
        List<UUID> shortSells) {
}
