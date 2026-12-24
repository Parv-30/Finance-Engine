package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.TextPiece;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The first reading: rows are words on one baseline, columns are the right edges of figures, and a
 * column is chosen by the date written above it.
 */
final class PositionalRows {

    /** Where the signing begins; its registration and director numbers would pass for figures. */
    private static final Pattern SIGNATURES = Pattern.compile("(?i)\\b(as per (our|my) (attached )?(audit )?report"
            + "|in terms of (our|my) (attached )?report|for and on behalf of|membership (no|number)|m\\. ?no\\b|din ?:)");

    private final ReaderRules rules;
    private final ReaderRules.Layout layout;

    PositionalRows(ReaderRules rules) {
        this.rules = rules;
        this.layout = rules.layout();
    }

    List<String> text(PageText page) {
        return rows(page.words()).stream().map(PositionalRows::joined).toList();
    }

    /** Empty when no one column is headed by each of the two period ends. */
    Optional<List<Row>> read(PageText page, LocalDate periodEnd) {
        List<List<TextPiece>> rows = aboveSignatures(rows(page.words()));
        Set<TextPiece> dated = datedWords(rows);
        List<Float> columns = columns(rows, dated);
        int firstData = firstDataRow(rows, dated, columns);
        List<List<TextPiece>> headings = rows.subList(0, firstData);
        List<TextPiece> noteHeadings = headings.stream().flatMap(List::stream)
                .filter(word -> rules.isNoteHeading(word.text()))
                .toList();
        List<Float> figureColumns = columns.stream()
                .filter(column -> noteHeadings.stream().noneMatch(note -> under(note, column)))
                .toList();
        Optional<Float> current = columnHeaded(periodEnd, headings, figureColumns);
        Optional<Float> previous = columnHeaded(periodEnd.minusYears(1), headings, figureColumns);
        if (current.isEmpty() || previous.isEmpty()) {
            return Optional.empty();
        }
        List<Row> read = new ArrayList<>();
        for (List<TextPiece> row : rows) {
            boolean data = read.size() >= firstData;
            String label = data ? label(row, columns, noteHeadings) : joined(row);
            read.add(new Row(page.part(), page.number(), joined(row), label,
                    data ? cell(row, current.get()) : null, data ? cell(row, previous.get()) : null));
        }
        return Optional.of(read);
    }

    private static List<List<TextPiece>> aboveSignatures(List<List<TextPiece>> rows) {
        return rows.stream().takeWhile(row -> !SIGNATURES.matcher(joined(row)).find()).toList();
    }

    private List<List<TextPiece>> rows(List<TextPiece> words) {
        List<List<TextPiece>> rows = new ArrayList<>();
        float baseline = Float.NEGATIVE_INFINITY;
        for (TextPiece word : words.stream().sorted(Comparator.comparing(TextPiece::baseline)).toList()) {
            if (word.baseline() - baseline > layout.rowTolerance()) {
                rows.add(new ArrayList<>());
                baseline = word.baseline();
            }
            rows.getLast().add(word);
        }
        return rows.stream().map(this::joinSigns).toList();
    }

    /** A bracket or minus sign printed apart must not be lost from its number. */
    private List<TextPiece> joinSigns(List<TextPiece> row) {
        List<TextPiece> joined = new ArrayList<>();
        for (TextPiece word : row.stream().sorted(Comparator.comparing(TextPiece::left)).toList()) {
            TextPiece last = joined.isEmpty() ? null : joined.getLast();
            if (last != null && word.left() - last.right() <= layout.signGap() && belongs(last.text(), word.text())) {
                joined.set(joined.size() - 1, new TextPiece(last.text() + word.text(), last.left(),
                        word.right(), last.baseline(), last.height()));
            } else {
                joined.add(word);
            }
        }
        return joined;
    }

    private static boolean belongs(String before, String after) {
        // A dash is joined so that its number is seen to be unreadable, not read without it.
        boolean sign = before.equals("(") || Figures.isDash(before);
        return sign && !after.isEmpty() && (Character.isDigit(after.charAt(0)) || after.charAt(0) == '(')
                || after.equals(")") && before.startsWith("(");
    }

    private static String joined(List<TextPiece> row) {
        return String.join(" ", row.stream().map(TextPiece::text).toList());
    }

    /** Words that are part of a date, or a year or day of a wrapped one, and so are no figures. */
    private Set<TextPiece> datedWords(List<List<TextPiece>> rows) {
        Set<TextPiece> dated = Collections.newSetFromMap(new IdentityHashMap<>());
        for (List<TextPiece> row : rows) {
            String text = joined(row);
            List<Dates.Found> found = new ArrayList<>(Dates.find(text));
            found.addAll(Dates.daysAndMonths(text, 2000));
            int start = 0;
            for (TextPiece word : row) {
                int from = start;
                int to = start + word.text().length();
                if (Figures.isBareYear(word.text())
                        || found.stream().anyMatch(date -> from < date.end() && to > date.start())) {
                    dated.add(word);
                }
                start = to + 1;
            }
        }
        return dated;
    }

    private List<Float> columns(List<List<TextPiece>> rows, Set<TextPiece> dated) {
        List<Float> rights = rows.stream().flatMap(List::stream)
                .filter(word -> Figures.isNumeric(word.text()) && !Figures.isIdentifier(word.text())
                        && !dated.contains(word))
                .map(TextPiece::right)
                .sorted()
                .toList();
        List<Float> columns = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= rights.size(); i++) {
            if (i == rights.size() || rights.get(i) - rights.get(i - 1) > layout.columnTolerance()) {
                if (i - start >= layout.minimumColumnFigures()) {
                    columns.add(rights.get((start + i - 1) / 2));
                }
                start = i;
            }
        }
        return columns;
    }

    private int firstDataRow(List<List<TextPiece>> rows, Set<TextPiece> dated, List<Float> columns) {
        for (int i = 0; i < rows.size(); i++) {
            boolean data = rows.get(i).stream().anyMatch(word -> Figures.isNumeric(word.text())
                    && !dated.contains(word) && columns.stream().anyMatch(column -> in(word, column)));
            if (data) {
                return i;
            }
        }
        return rows.size();
    }

    private Optional<Float> columnHeaded(LocalDate date, List<List<TextPiece>> headings, List<Float> columns) {
        List<Float> matching = columns.stream()
                .filter(column -> date.equals(headingDate(column, headings, columns)))
                .toList();
        return matching.size() == 1 ? Optional.of(matching.getFirst()) : Optional.empty();
    }

    /** The lowest date written above the column; titles stand higher. */
    private LocalDate headingDate(float column, List<List<TextPiece>> headings, List<Float> columns) {
        double spacing = columns.stream()
                .filter(other -> other != column)
                .mapToDouble(other -> Math.abs(other - column))
                .min()
                .orElse(0);
        double right = column + spacing * layout.headingOverhang();
        double left = right - spacing;
        String above = String.join(" ", headings.stream()
                .flatMap(List::stream)
                .filter(word -> (word.left() + word.right()) / 2 > left && (word.left() + word.right()) / 2 <= right)
                .map(TextPiece::text)
                .toList());
        List<Dates.Found> found = Dates.find(above);
        return found.isEmpty() ? null : found.getLast().date();
    }

    private boolean in(TextPiece word, float column) {
        return Math.abs(word.right() - column) <= layout.columnTolerance();
    }

    private boolean under(TextPiece noteHeading, float x) {
        return x >= noteHeading.left() - layout.noteReach() && x <= noteHeading.right() + layout.noteReach();
    }

    private String cell(List<TextPiece> row, float column) {
        return row.stream()
                .filter(word -> in(word, column) && Figures.isCell(word.text()))
                .map(TextPiece::text)
                .findFirst()
                .orElse(null);
    }

    private String label(List<TextPiece> row, List<Float> columns, List<TextPiece> noteHeadings) {
        List<String> words = new ArrayList<>(row.stream()
                .filter(word -> !(Figures.isCell(word.text())
                        && columns.stream().anyMatch(column -> in(word, column))))
                .filter(word -> !(Figures.isNoteNumber(word.text())
                        && noteHeadings.stream().anyMatch(note -> under(note, (word.left() + word.right()) / 2))))
                .map(TextPiece::text)
                .toList());
        while (!words.isEmpty() && Figures.isDash(words.getLast())) {
            words.removeLast();
        }
        return String.join(" ", words);
    }
}
