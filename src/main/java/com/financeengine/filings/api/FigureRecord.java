package com.financeengine.filings.api;

import java.math.BigDecimal;

/**
 * A figure as reported, with where it comes from: a page for a sheet, a tag and context for XBRL.
 */
public record FigureRecord(Item item, BigDecimal value, Integer page, String tag, String context) {
}
