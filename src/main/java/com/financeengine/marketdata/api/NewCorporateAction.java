package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param ratioFrom for a SPLIT the old face value; for a BONUS the number of new shares (a); else null
 * @param ratioTo for a SPLIT the new face value; for a BONUS the number of shares held (b) that earns
 *        them; else null
 * @param newIsin null unless the action changed the ISIN
 * @param factor for RIGHTS, MERGER and DEMERGER what earlier prices are multiplied by, null if the
 *        owner does not know it; else null
 * @param sourceUrl where the action was announced
 */
public record NewCorporateAction(String isin, LocalDate exDate, ActionKind kind, BigDecimal ratioFrom,
        BigDecimal ratioTo, String newIsin, BigDecimal factor, String sourceUrl) {
}
