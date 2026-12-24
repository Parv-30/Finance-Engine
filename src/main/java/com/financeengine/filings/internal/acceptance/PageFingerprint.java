package com.financeengine.filings.internal.acceptance;

import com.financeengine.filings.internal.pdf.TextPiece;
import com.financeengine.filings.internal.statement.PageMarks;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Tells a copy of a statement page: re-saved, stamped or bound into a bigger file, it is not a second
 * witness of its figures. Another filing that prints a page mostly the same counts as a copy too: in
 * doubt a statement stays held.
 */
public final class PageFingerprint {

    private static final Pattern NUMBER = Pattern.compile("\\(?-?\\d[\\d,]*(\\.\\d+)?\\)?");

    private PageFingerprint() {
    }

    /** @param words of the page, with their positions */
    public static PageMarks marks(int page, List<String> lines, List<TextPiece> words) {
        Set<String> printed = new HashSet<>();
        lines.forEach(line -> addLine(line, printed));
        Set<String> figures = new HashSet<>();
        words.stream()
                // Amounts only: dates and note numbers stand alike in different documents.
                .filter(word -> NUMBER.matcher(word.text()).matches()
                        && (word.text().contains(".") || word.text().contains(",")))
                .forEach(word -> figures.add(value(word.text()) + "@" + Math.round(word.right()) + ","
                        + Math.round(word.baseline())));
        return new PageMarks(page, printed, figures);
    }

    /** True if a page of one is mostly a page of the other, or if there is nothing to compare. */
    static boolean copies(List<PageMarks> one, List<PageMarks> other) {
        if (blank(one) || blank(other)) {
            return true;
        }
        return one.stream().anyMatch(page -> other.stream().anyMatch(
                against -> mostly(page, against, PageMarks::lines)
                        || mostly(page, against, PageMarks::figures)));
    }

    private static boolean blank(List<PageMarks> pages) {
        return pages.stream().allMatch(page -> page.lines().isEmpty() && page.figures().isEmpty());
    }

    // Half of the smaller page or more, so that what a stamp or a binding adds does not matter.
    private static boolean mostly(PageMarks one, PageMarks other, Function<PageMarks, Set<String>> marks) {
        Set<String> common = new HashSet<>(marks.apply(one));
        common.retainAll(marks.apply(other));
        int smaller = Math.min(marks.apply(one).size(), marks.apply(other).size());
        return smaller > 0 && common.size() * 2 >= smaller;
    }

    // A line ending in two figures, as its letters and those figures.
    private static void addLine(String line, Set<String> printed) {
        String[] words = line.strip().split("\\s+");
        int count = words.length;
        if (count < 2 || !NUMBER.matcher(words[count - 2]).matches()
                || !NUMBER.matcher(words[count - 1]).matches()) {
            return;
        }
        String label = String.join("", Arrays.asList(words).subList(0, count - 2))
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}]", "");
        printed.add(label + "|" + value(words[count - 2]) + "|" + value(words[count - 1]));
    }

    private static String value(String number) {
        String sign = number.startsWith("(") || number.startsWith("-") ? "-" : "";
        return sign + new BigDecimal(number.replaceAll("[(),-]", "")).stripTrailingZeros().toPlainString();
    }
}
