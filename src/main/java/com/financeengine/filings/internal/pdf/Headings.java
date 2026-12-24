package com.financeengine.filings.internal.pdf;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Bold lines that the layout shows to be a heading: a few of them, above plain text of the same
 * column that starts with a capital, and broken off although the next word had room. Bold words
 * that only wrapped within a sentence are not one.
 */
final class Headings {

    private static final int MOST_LINES = 4;
    // how far apart the left edges of one column's lines may be
    private static final float SAME_COLUMN = 20;
    private static final float SPACE = 3;
    // a font's own bullet mark may stand before the first letter
    private static final Pattern CAPITAL_START = Pattern.compile("[\\p{Cc}\\s•]*+\\p{Lu}.*");
    private static final Pattern HEADING_START = Pattern.compile("[\\p{Cc}\\s]*+[\\p{Lu}\\p{N}].*");
    private static final Pattern HEADING_END = Pattern.compile(".*[\\p{L})]");

    private Headings() {
    }

    static List<Heading> in(List<PlacedLine> lines) {
        List<Heading> found = new ArrayList<>();
        for (int first = 0; first < lines.size(); first++) {
            if (!lines.get(first).bold()) {
                continue;
            }
            int after = first + 1;
            while (after < lines.size() && lines.get(after).bold()) {
                after++;
            }
            if (after < lines.size() && after - first <= MOST_LINES && isHeading(lines, first, after)) {
                found.add(new Heading(first, after - 1));
            }
            first = after - 1;
        }
        return found;
    }

    private static boolean isHeading(List<PlacedLine> lines, int first, int after) {
        PlacedLine last = lines.get(after - 1);
        PlacedLine next = lines.get(after);
        return !next.startsBold()
                && HEADING_START.matcher(lines.get(first).text()).matches()
                && HEADING_END.matcher(last.text()).matches()
                && CAPITAL_START.matcher(next.text()).matches()
                && sameColumn(last, next)
                && last.right() + SPACE + next.firstWordRight() - next.left() <= margin(lines, after);
    }

    private static boolean sameColumn(PlacedLine one, PlacedLine other) {
        return Math.abs(one.left() - other.left()) <= SAME_COLUMN;
    }

    /** How far the plain lines under it reach. */
    private static float margin(List<PlacedLine> lines, int from) {
        float margin = 0;
        for (int at = from; at < lines.size() && !lines.get(at).bold() && sameColumn(lines.get(at), lines.get(from)); at++) {
            margin = Math.max(margin, lines.get(at).right());
        }
        return margin;
    }
}
