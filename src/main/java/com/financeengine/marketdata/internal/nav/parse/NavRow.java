package com.financeengine.marketdata.internal.nav.parse;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A readable data row. The ISINs, plan and option are null when missing.
 *
 * @param lineNumber counted from 1, the header line
 * @param nav zero or more, with the digits the file gave
 */
public record NavRow(int lineNumber, String rawLine, int schemeCode, String isinGrowth, String isinReinvestment,
        String name, String plan, String option, BigDecimal nav, LocalDate date) {
}
