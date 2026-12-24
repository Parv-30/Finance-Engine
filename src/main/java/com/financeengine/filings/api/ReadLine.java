package com.financeengine.filings.api;

import java.math.BigDecimal;

/**
 * A printed line of a read.
 *
 * @param item null for a line with figures that no label matched
 * @param currentToken as printed, null if blank
 * @param value of the item, which may add up several lines; null if the line matched nothing
 * @param unitScale rupees in one unit of the value; 1 for per share figures and counts
 * @param problem what is wrong with the item, or null
 */
public record ReadLine(Item item, ReadSection section, int page, String text, String currentToken,
        String previousToken, BigDecimal value, BigDecimal unitScale, String problem) {
}
