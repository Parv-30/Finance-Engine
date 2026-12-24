package com.financeengine.filings.internal.extract;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The second reading: line by line in the file's order, without positions. The two figures at the
 * end of a line belong to the two dates of the heading, in the heading's order.
 */
final class FileOrderRows {

    private final ReaderRules rules;

    FileOrderRows(ReaderRules rules) {
        this.rules = rules;
    }

    Optional<List<Row>> read(PageText page, LocalDate periodEnd) {
        List<String> lines = page.fileLines().stream()
                .map(line -> line.replaceAll("\\(\\s+", "(").replaceAll("\\s+\\)", ")").strip())
                .toList();
        int firstData = firstDataLine(lines);
        List<String> headings = lines.subList(0, firstData);
        List<LocalDate> dates = dates(headings);
        if (dates.size() < 2) {
            return Optional.empty();
        }
        LocalDate left = dates.get(dates.size() - 2);
        LocalDate right = dates.getLast();
        boolean currentFirst = left.equals(periodEnd) && right.equals(periodEnd.minusYears(1));
        if (!currentFirst && !(right.equals(periodEnd) && left.equals(periodEnd.minusYears(1)))) {
            return Optional.empty();
        }
        boolean notes = headings.stream()
                .flatMap(line -> Arrays.stream(line.split("\\s+")))
                .anyMatch(rules::isNoteHeading);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            rows.add(row(page, lines.get(i), i >= firstData, currentFirst, notes));
        }
        return Optional.of(rows);
    }

    private int firstDataLine(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!Dates.find(line).isEmpty() || !Dates.daysAndMonths(line, 2000).isEmpty()) {
                continue;
            }
            // Both years' figures: a running footer ending in a page number has only one.
            String[] words = line.split("\\s+");
            if (words.length < 2) {
                continue;
            }
            String before = words[words.length - 2];
            String last = words[words.length - 1];
            if (Figures.isCell(before) && Figures.isNumeric(last) && !Figures.isBareYear(last)) {
                return i;
            }
        }
        return lines.size();
    }

    /** Whole dates, and days and months on one line completed by as many years on the next. */
    private List<LocalDate> dates(List<String> headings) {
        List<LocalDate> dates = new ArrayList<>();
        List<Dates.Found> waiting = List.of();
        for (String line : headings) {
            List<Dates.Found> whole = columnDates(line);
            List<Integer> years = Dates.years(line);
            if (!whole.isEmpty()) {
                whole.forEach(found -> dates.add(found.date()));
                waiting = List.of();
            } else if (!waiting.isEmpty() && years.size() == waiting.size()) {
                for (int i = 0; i < years.size(); i++) {
                    dates.add(waiting.get(i).date().withYear(years.get(i)));
                }
                waiting = List.of();
            } else {
                waiting = Dates.daysAndMonths(line, 2000);
            }
        }
        return dates;
    }

    /** A financial year on its own is a footer or a title; a column heading line has both. */
    private static List<Dates.Found> columnDates(String line) {
        List<Dates.Found> found = Dates.find(line);
        boolean lone = found.size() == 1 && found.getFirst().financialYear();
        return lone ? List.of() : found;
    }

    private Row row(PageText page, String line, boolean data, boolean currentFirst, boolean notes) {
        List<String> words = line.isEmpty() ? List.of() : List.of(line.split("\\s+"));
        int figuresFrom = words.size();
        while (data && figuresFrom > 0 && Figures.isCell(words.get(figuresFrom - 1))) {
            figuresFrom--;
        }
        List<String> figures = words.subList(figuresFrom, words.size());
        String label = String.join(" ", words.subList(0, figuresFrom));
        if (notes && figures.size() == 3 && Figures.isNoteNumber(figures.getFirst())) {
            figures = figures.subList(1, 3);
        } else if (notes && figures.size() == 2 && Figures.isNoteNumber(figures.getFirst())) {
            // One of the two years may be blank; which figure is which cannot be told.
            figures = List.of();
        }
        boolean both = figures.size() == 2;
        return new Row(page.part(), page.number(), line, label,
                both ? figures.get(currentFirst ? 0 : 1) : null,
                both ? figures.get(currentFirst ? 1 : 0) : null);
    }
}
