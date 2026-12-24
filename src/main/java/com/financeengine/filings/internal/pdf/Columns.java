package com.financeengine.filings.internal.pdf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Whether a page has text side by side, which lines arranged by position mix together: a strip down
 * the page that hardly a row crosses, with several words to a side on many rows.
 */
final class Columns {

    // a wider gap than between the words of a line
    private static final float GUTTER = 10;
    private static final int PROSE_WORDS = 3;

    private record Span(float left, float right, int words) {
    }

    private Columns() {
    }

    static boolean sideBySide(List<TextPiece> words) {
        List<List<Span>> rows = rows(words);
        float left = (float) words.stream().mapToDouble(TextPiece::left).min().orElse(0);
        float right = (float) words.stream().mapToDouble(TextPiece::right).max().orElse(0);
        for (float across = left + (right - left) / 4; across < right - (right - left) / 4; across += 2) {
            if (parts(rows, across)) {
                return true;
            }
        }
        return false;
    }

    private static boolean parts(List<List<Span>> rows, float across) {
        long crossing = rows.stream()
                .filter(row -> row.stream().anyMatch(span -> span.left() < across && span.right() > across))
                .count();
        long before = rows.stream()
                .filter(row -> row.stream().anyMatch(span -> span.right() <= across && span.words() >= PROSE_WORDS))
                .count();
        long beyond = rows.stream()
                .filter(row -> row.stream().anyMatch(span -> span.left() >= across && span.words() >= PROSE_WORDS))
                .count();
        return crossing * 10 <= rows.size() && before * 4 >= rows.size() && beyond * 4 >= rows.size();
    }

    /** Each printed row as the runs of words that stand together. */
    private static List<List<Span>> rows(List<TextPiece> words) {
        List<TextPiece> downwards = words.stream().sorted(Comparator.comparingDouble(TextPiece::baseline)).toList();
        List<List<Span>> rows = new ArrayList<>();
        List<TextPiece> row = new ArrayList<>();
        for (TextPiece word : downwards) {
            if (!row.isEmpty() && word.baseline() - row.getFirst().baseline() > word.height() / 2) {
                rows.add(spans(row));
                row.clear();
            }
            row.add(word);
        }
        if (!row.isEmpty()) {
            rows.add(spans(row));
        }
        return rows;
    }

    private static List<Span> spans(List<TextPiece> row) {
        List<Span> spans = new ArrayList<>();
        row.stream().sorted(Comparator.comparingDouble(TextPiece::left)).forEach(word -> {
            Span last = spans.isEmpty() ? null : spans.getLast();
            if (last != null && word.left() - last.right() < GUTTER) {
                spans.set(spans.size() - 1,
                        new Span(last.left(), Math.max(last.right(), word.right()), last.words() + 1));
            } else {
                spans.add(new Span(word.left(), word.right(), 1));
            }
        });
        return spans;
    }
}
