package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.TextPiece;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Parts a page that prints a statement as two columns side by side. Each side must show by itself
 * that it is a table of its own: a unit caption, headings for the same two dates in the same order
 * as the other side, and labelled lines of figures. A page that does not is left whole.
 */
final class Spreads {

    // Far wider than the space between words; the blank strip between two columns of a spread.
    private static final float GUTTER = 20;
    private static final int LEAST_FIGURE_LINES = 2;

    private final ReaderRules rules;
    private final Function<PageText, List<String>> text;

    Spreads(ReaderRules rules, Function<PageText, List<String>> text) {
        this.rules = rules;
        this.text = text;
    }

    /**
     * The left and the right side of a spread, or the page as it is. The sides keep no file order
     * lines: the file's own order already runs column by column, so it is read from the whole page.
     */
    List<PageText> columns(PageText page) {
        List<List<PageText>> found = new ArrayList<>();
        for (float across : gutters(page.words())) {
            List<PageText> sides = List.of(side(page, word -> word.right() < across),
                    side(page, word -> word.left() > across));
            if (areTwoTables(sides.get(0), sides.get(1))) {
                found.add(sides);
            }
        }
        return found.size() == 1 ? found.getFirst() : List.of(page);
    }

    private static PageText side(PageText page, Predicate<TextPiece> on) {
        return new PageText(page.number(), page.part(), page.words().stream().filter(on).toList(), List.of());
    }

    /** The middles of the blank strips down the page, near enough to its middle. */
    private static List<Float> gutters(List<TextPiece> words) {
        List<TextPiece> across = words.stream().sorted(Comparator.comparingDouble(TextPiece::left)).toList();
        List<Float> gutters = new ArrayList<>();
        if (across.isEmpty()) {
            return gutters;
        }
        float start = across.getFirst().left();
        float end = (float) across.stream().mapToDouble(TextPiece::right).max().orElseThrow();
        float quarter = (end - start) / 4;
        float reached = start;
        for (TextPiece word : across) {
            float middle = (reached + word.left()) / 2;
            if (word.left() - reached >= GUTTER && middle > start + quarter && middle < end - quarter) {
                gutters.add(middle);
            }
            reached = Math.max(reached, word.right());
        }
        return gutters;
    }

    private boolean areTwoTables(PageText left, PageText right) {
        List<String> one = text.apply(left);
        List<String> other = text.apply(right);
        List<LocalDate> dates = headedDates(one);
        return dates.size() == 2 && !dates.getFirst().equals(dates.getLast()) && dates.equals(headedDates(other))
                && isTable(one) && isTable(other);
    }

    private boolean isTable(List<String> lines) {
        return lines.stream().anyMatch(line -> !rules.unitsIn(line).isEmpty())
                && lines.stream().filter(Spreads::isFigureLine).count() >= LEAST_FIGURE_LINES;
    }

    /** The last two dates above the first line of figures. */
    private static List<LocalDate> headedDates(List<String> lines) {
        List<LocalDate> dates = lines.stream()
                .takeWhile(line -> !isFigureLine(line))
                .flatMap(line -> Dates.find(line).stream())
                .map(Dates.Found::date)
                .toList();
        return dates.subList(Math.max(0, dates.size() - 2), dates.size());
    }

    /** A label and then two figures. */
    private static boolean isFigureLine(String line) {
        String[] words = line.split(" ");
        if (words.length < 3 || Figures.isCell(words[0]) || !Dates.find(line).isEmpty()) {
            return false;
        }
        String before = words[words.length - 2];
        String last = words[words.length - 1];
        return Figures.isCell(before) && Figures.isCell(last)
                && (Figures.isNumeric(before) || Figures.isNumeric(last));
    }
}
