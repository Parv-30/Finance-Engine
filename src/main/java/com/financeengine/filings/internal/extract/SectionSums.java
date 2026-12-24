package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Whether the lines of each balance sheet section add to its total, and totals to the totals above
 * them. A sum with an unknown line that does not come out is not judged.
 */
final class SectionSums {

    /** @param witnessed rows that are in a sum that holds for the year asked */
    record Result(Set<Row> witnessed, List<Problem> problems) {
    }

    private final ReaderRules rules;
    private final Function<Row, String> year;
    private final Set<Row> witnessed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Problem> problems = new ArrayList<>();
    private final List<Row> lines = new ArrayList<>();
    private final List<Row> totals = new ArrayList<>();

    private SectionSums(ReaderRules rules, Function<Row, String> year) {
        this.rules = rules;
        this.year = year;
    }

    static Result check(ReaderRules rules, List<Row> rows) {
        SectionSums current = new SectionSums(rules, Row::current);
        SectionSums previous = new SectionSums(rules, Row::previous);
        current.walk(rows);
        previous.walk(rows);
        List<Problem> problems = new ArrayList<>(current.problems);
        problems.addAll(previous.problems);
        return new Result(current.witnessed, problems.stream().distinct().toList());
    }

    private void walk(List<Row> rows) {
        for (Row row : rows) {
            if (row.part() != StatementPart.BALANCE_SHEET) {
                continue;
            }
            String label = rules.tidy(row.label());
            if (!row.hasFigures()) {
                if (rules.section(label).map(ReaderRules.Section::reset).orElse(false)) {
                    lines.clear();
                    totals.clear();
                }
            } else if (rules.isTotal(label)) {
                close(row);
            } else {
                lines.add(row);
            }
        }
    }

    /** The total covers the lines since the last total and any number of the totals before them. */
    private void close(Row total) {
        Optional<BigDecimal> printed = Figures.value(year.apply(total));
        boolean unknownLine = false;
        BigDecimal sum = BigDecimal.ZERO;
        for (Row line : lines) {
            Optional<BigDecimal> value = Figures.value(year.apply(line));
            unknownLine |= value.isEmpty();
            sum = sum.add(value.orElse(BigDecimal.ZERO));
        }
        int covered = printed.isPresent() ? covered(printed.get(), sum) : -1;
        if (covered >= 0) {
            List<Row> before = totals.subList(totals.size() - covered, totals.size());
            // Rounding is no problem to report, but only an exact sum witnesses its lines.
            if (isExact(printed.get(), sum, before)) {
                witness(lines);
                witness(before);
                witness(List.of(total));
            }
            before.clear();
        } else if (printed.isPresent() && !unknownLine && !(lines.isEmpty() && totals.isEmpty())) {
            problems.add(new Problem(Problem.Kind.SECTION_SUM, null,
                    "page " + total.page() + ": the lines above do not add to \"" + total.text() + "\""));
        }
        lines.clear();
        totals.add(total);
    }

    /** How many earlier totals belong to this one, or -1 if no number of them comes out. */
    private int covered(BigDecimal printed, BigDecimal ofLines) {
        BigDecimal sum = ofLines;
        for (int count = 0; count <= totals.size(); count++) {
            if (count > 0) {
                sum = sum.add(Figures.value(year.apply(totals.get(totals.size() - count))).orElse(BigDecimal.ZERO));
            }
            // One line or one earlier total alone proves nothing unless it is the section's own line.
            boolean isSum = !lines.isEmpty() || count >= 2;
            if (isSum && printed.subtract(sum).abs().compareTo(rules.layout().sumTolerance()) <= 0) {
                return count;
            }
        }
        return -1;
    }

    private boolean isExact(BigDecimal printed, BigDecimal ofLines, List<Row> before) {
        BigDecimal sum = ofLines;
        for (Row earlier : before) {
            sum = sum.add(Figures.value(year.apply(earlier)).orElse(BigDecimal.ZERO));
        }
        return printed.subtract(sum).abs().compareTo(printed.ulp().divide(BigDecimal.valueOf(2))) <= 0;
    }

    private void witness(List<Row> rows) {
        witnessed.addAll(rows);
    }
}
