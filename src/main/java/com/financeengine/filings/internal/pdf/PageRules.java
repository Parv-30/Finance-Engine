package com.financeengine.filings.internal.pdf;

import java.util.List;
import java.util.Map;

/**
 * How a statement's page is recognised. To be adjusted once real report layouts have been looked at.
 *
 * @param headings lower case, without "standalone", "consolidated" or "audited"
 * @param headingLines how far down the page the heading and the basis may be
 * @param minimumFigureLines lines ending in two figures, the two years
 */
public record PageRules(Map<StatementPart, List<String>> headings, int headingLines,
        int minimumFigureLines) {

    public static final PageRules DEFAULTS = new PageRules(
            Map.of(StatementPart.BALANCE_SHEET, List.of("balance sheet"),
                    StatementPart.PROFIT_AND_LOSS, List.of(
                            "statement of profit and loss", "statement of profit & loss",
                            "profit and loss account", "profit & loss account")),
            8, 5);
}
