package com.financeengine.filings.internal.pdf;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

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

    private static final Pattern IGNORED_WORDS = Pattern.compile("\\b(standalone|consolidated|audited)\\b");
    /** What may follow a heading; anything else makes it a sentence or a contents entry. */
    private static final String AFTER_HEADING = "( ?" + PageTitles.CONTINUED
            + "| " + PageTitles.PERIOD + "| " + PageTitles.UNIT_CAPTION + ")*";

    /** @param line as {@link PageTitles#plain} gives it */
    boolean isHeading(String line, StatementPart part) {
        String text = IGNORED_WORDS.matcher(line).replaceAll("").replaceAll("\\s+", " ").strip();
        return headings.getOrDefault(part, List.of()).stream()
                .anyMatch(heading -> text.matches(Pattern.quote(heading) + AFTER_HEADING));
    }
}
