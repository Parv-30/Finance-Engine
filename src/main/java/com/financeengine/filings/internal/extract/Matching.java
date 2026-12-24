package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/** Gives rows to items by their labels, and adds up the items printed in parts. */
final class Matching {

    /** @param figureRows the rows each figure was made of */
    record Result(Map<Item, ReadFigure> figures, Map<Item, List<Row>> figureRows, List<Problem> problems,
            List<SourceLine> unmatched) {
    }

    private static final Pattern SHARE_OF_PROFIT =
            Pattern.compile("\\bshare (of|in) (the )?(net )?\\(?(profit|loss)\\b");

    private final ReaderRules rules;
    private final ReportingKind kind;
    private final BigDecimal unitScale;
    private final Map<Item, List<Candidate>> candidates = new EnumMap<>(Item.class);
    private final Map<Item, ReadFigure> figures = new EnumMap<>(Item.class);
    private final Map<Item, List<Row>> figureRows = new EnumMap<>(Item.class);
    private final List<Problem> problems = new ArrayList<>();
    private final List<SourceLine> unmatched = new ArrayList<>();

    private final Set<Row> unmatchedTaxRows = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Row> unmatchedRows = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Row> profitRows = Collections.newSetFromMap(new IdentityHashMap<>());

    private record Candidate(ReaderRules.Label label, Row row) {
    }

    private record Sum(BigDecimal value, BigDecimal previous, BigDecimal unitScale, List<Candidate> from) {
    }

    private Matching(ReaderRules rules, ReportingKind kind, BigDecimal unitScale) {
        this.rules = rules;
        this.kind = kind;
        this.unitScale = unitScale;
    }

    static Result match(ReaderRules rules, ReportingKind kind, BigDecimal unitScale, List<Row> rows) {
        Matching matching = new Matching(rules, kind, unitScale);
        matching.sortByLabel(rows);
        matching.dropProfitBeforeShare(rows);
        matching.candidates.forEach(matching::decide);
        matching.holdPartlyReadSums(rows);
        matching.holdBankLiabilities(rows);
        matching.holdTax(rows);
        matching.holdProfitBeforeShare(rows);
        return new Result(matching.figures, matching.figureRows, matching.problems, matching.unmatched);
    }

    private void sortByLabel(List<Row> rows) {
        String section = "";
        Set<String> headingsSeen = new HashSet<>();
        boolean afterPlainText = false;
        int page = 0;
        for (Row row : rows) {
            String label = rules.tidy(row.label());
            afterPlainText &= row.page() == page;
            page = row.page();
            if (!row.hasFigures()) {
                Optional<ReaderRules.Section> heading = rules.section(label);
                if (heading.isPresent()) {
                    section = heading.get().name();
                    headingsSeen.add(section);
                } else if (rules.mayHeadAnotherSection(label)
                        || section.equals("expenditure") && rules.endsExpenditure(label)) {
                    section = "";
                }
                if (!label.isEmpty()) {
                    afterPlainText = heading.isEmpty() && !rules.isSubheading(label);
                }
                continue;
            }
            take(row, label, section, afterPlainText);
            afterPlainText = false;
            // A total closes what it sums; what follows needs a heading of its own.
            if ((section.endsWith("current-liabilities") || section.equals("expenditure")) && rules.isTotal(label)) {
                section = "";
            }
        }
        requireBothLiabilityHeadings(headingsSeen);
    }

    private void take(Row row, String label, String section, boolean afterPlainText) {
        List<ReaderRules.Label> matched = rules.labels(kind, row.part(), section, label).stream()
                // A share of associates above the tax is already inside the profit before tax.
                .filter(found -> found.item() != Item.OTHER_AFTER_TAX || candidates.containsKey(Item.TAX))
                .toList();
        // The last line of a wrapped label can read as another label.
        if (afterPlainText && !matched.isEmpty() && rules.startsLowerCase(row.label())) {
            matched.stream().map(ReaderRules.Label::item).distinct().forEach(item -> problem(
                    Problem.Kind.WRAPPED_LABEL, item,
                    "a line on page " + row.page() + " may be the end of a longer label"));
            matched = List.of();
        }
        for (ReaderRules.Label found : matched) {
            candidates.computeIfAbsent(found.item(), item -> new ArrayList<>()).add(new Candidate(found, row));
            if (found.item() == Item.PROFIT_BEFORE_TAX || found.item() == Item.PROFIT_AFTER_TAX) {
                profitRows.add(row);
            }
        }
        if (matched.isEmpty()) {
            unmatched.add(source(row, null));
            unmatchedRows.add(row);
            if (section.equals("tax") || rules.hasTaxWord(label)) {
                unmatchedTaxRows.add(row);
            }
        }
    }

    /**
     * With associates, "profit after tax" may stand before their share and "profit for the year"
     * after it. The first is set aside only if the three lines add up in both years.
     */
    private void dropProfitBeforeShare(List<Row> rows) {
        List<Candidate> profits = candidates.getOrDefault(Item.PROFIT_AFTER_TAX, List.of());
        List<Candidate> shares = candidates.getOrDefault(Item.OTHER_AFTER_TAX, List.of());
        if (profits.size() != 2 || shares.size() != 1) {
            return;
        }
        Row before = profits.get(0).row();
        Row share = shares.getFirst().row();
        Row after = profits.get(1).row();
        boolean inOrder = indexOf(rows, before) < indexOf(rows, share)
                && indexOf(rows, share) < indexOf(rows, after);
        if (inOrder && rules.tidy(before.label()).equals("profit after tax")
                && addsUp(before, share, after, Row::current) && addsUp(before, share, after, Row::previous)) {
            profits.removeFirst();
        }
    }

    /** A share of profit printed below the profit taken means that profit is not the last one. */
    private void holdProfitBeforeShare(List<Row> rows) {
        for (Row profit : figureRows.getOrDefault(Item.PROFIT_AFTER_TAX, List.of())) {
            boolean followed = rows.stream()
                    .skip(indexOf(rows, profit) + 1L)
                    .anyMatch(row -> row.part() == profit.part() && row.hasFigures()
                            && SHARE_OF_PROFIT.matcher(rules.tidy(row.label())).find());
            if (followed) {
                figures.remove(Item.PROFIT_AFTER_TAX);
                figureRows.remove(Item.PROFIT_AFTER_TAX);
                problem(Problem.Kind.SHARE_AFTER_PROFIT, Item.PROFIT_AFTER_TAX,
                        "a share of profit is printed below it");
                return;
            }
        }
    }

    /**
     * A sum with a part that may be absent: an unmatched line among its parts, or following them, may
     * be that part under other words.
     */
    private void holdPartlyReadSums(List<Row> rows) {
        List<Item> doubtful = figures.keySet().stream()
                .filter(item -> mayLackAPart(item) && hasUnmatchedLineAmong(rows, figureRows.get(item)))
                .toList();
        for (Item item : doubtful) {
            figures.remove(item);
            figureRows.remove(item);
            problem(Problem.Kind.PART_MISSING, item, "a line beside its parts matched no label");
        }
    }

    /**
     * A bank may print liabilities under lines of their own, such as policyholders' funds. Any
     * unmatched line from the reserves to the total may be one.
     */
    private void holdBankLiabilities(List<Row> rows) {
        List<Row> parts = figureRows.get(Item.TOTAL_LIABILITIES);
        if (kind == ReportingKind.BANK && parts != null && hasUnmatchedLiability(rows, parts)) {
            figures.remove(Item.TOTAL_LIABILITIES);
            figureRows.remove(Item.TOTAL_LIABILITIES);
            problem(Problem.Kind.PART_MISSING, Item.TOTAL_LIABILITIES, "a line among its parts matched no label");
        }
    }

    private boolean hasUnmatchedLiability(List<Row> rows, List<Row> parts) {
        int first = parts.stream().mapToInt(part -> indexOf(rows, part)).min().orElseThrow();
        int last = parts.stream().mapToInt(part -> indexOf(rows, part)).max().orElseThrow();
        Set<Row> reserves = Collections.newSetFromMap(new IdentityHashMap<>());
        candidates.getOrDefault(Item.EQUITY, List.of()).stream()
                .filter(candidate -> candidate.label().component().equals("reserves"))
                .forEach(candidate -> reserves.add(candidate.row()));
        List<Row> statement = rows.stream()
                .filter(row -> row.part() == rows.get(first).part() && row.hasFigures())
                .toList();
        int from = indexOf(statement, rows.get(first));
        while (from > 0 && !reserves.contains(statement.get(from - 1)) && !isTotal(statement.get(from - 1))) {
            from--;
        }
        int to = indexOf(statement, rows.get(last));
        while (to + 1 < statement.size() && !isTotal(statement.get(to + 1))) {
            to++;
        }
        return statement.subList(from, to + 1).stream().anyMatch(unmatchedRows::contains);
    }

    private boolean isTotal(Row row) {
        return rules.isTotal(rules.tidy(row.label()));
    }

    private boolean mayLackAPart(Item item) {
        return candidates.get(item).stream()
                .anyMatch(part -> rules.hasOptionalComponents(kind, item, part.label().alternative()));
    }

    private boolean hasUnmatchedLineAmong(List<Row> rows, List<Row> parts) {
        int first = parts.stream().mapToInt(part -> indexOf(rows, part)).min().orElseThrow();
        int last = parts.stream().mapToInt(part -> indexOf(rows, part)).max().orElseThrow();
        for (int i = first + 1; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.part() != rows.get(first).part() || !row.hasFigures()) {
                continue;
            }
            if (unmatchedRows.contains(row)) {
                return true;
            }
            if (i > last) {
                return false;
            }
        }
        return false;
    }

    private boolean addsUp(Row before, Row share, Row after, Function<Row, String> year) {
        Optional<BigDecimal> first = Figures.value(year.apply(before));
        Optional<BigDecimal> second = Figures.value(year.apply(share));
        Optional<BigDecimal> total = Figures.value(year.apply(after));
        return first.isPresent() && second.isPresent() && total.isPresent()
                && !differ(first.get().add(second.get()), total.get());
    }

    private static int indexOf(List<Row> rows, Row row) {
        return IntStream.range(0, rows.size()).filter(i -> rows.get(i) == row).findFirst().orElseThrow();
    }

    /** With one heading unrecognised, its borrowings could be taken for the other's. */
    private void requireBothLiabilityHeadings(Set<String> seen) {
        if (seen.contains("non-current-liabilities") && seen.contains("current-liabilities")) {
            return;
        }
        for (Item item : List.of(Item.BORROWINGS_LONG, Item.BORROWINGS_SHORT)) {
            if (candidates.remove(item) != null) {
                problem(Problem.Kind.HEADING, item,
                        "the current and non-current liability headings were not both found");
            }
        }
    }

    /** A tax line left out of the block would make the tax read too small or too large. */
    private void holdTax(List<Row> rows) {
        for (Row taxRow : figureRows.getOrDefault(Item.TAX, List.of())) {
            int at = indexOf(rows, taxRow);
            if (unmatchedTaxLine(rows, at, -1) || unmatchedTaxLine(rows, at, 1)) {
                figures.remove(Item.TAX);
                figureRows.remove(Item.TAX);
                problem(Problem.Kind.TAX_LINE, Item.TAX, "a tax line beside it matched no label");
                return;
            }
        }
    }

    private boolean unmatchedTaxLine(List<Row> rows, int from, int step) {
        for (int i = from + step; i >= 0 && i < rows.size(); i += step) {
            Row row = rows.get(i);
            if (row.part() != rows.get(from).part() || !row.hasFigures()) {
                continue;
            }
            if (profitRows.contains(row) || rules.endsBlock(rules.tidy(row.label()))) {
                return false;
            }
            if (unmatchedTaxRows.contains(row)) {
                return true;
            }
        }
        return false;
    }

    private void decide(Item item, List<Candidate> found) {
        Map<String, Row> components = new LinkedHashMap<>();
        for (Candidate candidate : found) {
            String key = candidate.label().alternative() + "/" + candidate.label().component();
            Row other = components.putIfAbsent(key, candidate.row());
            if (other != null && other != candidate.row()) {
                problem(Problem.Kind.LABEL_TWICE, item, "two lines match, on pages " + other.page()
                        + " and " + candidate.row().page());
                return;
            }
        }
        if (reportedMalformed(item, found)) {
            return;
        }
        List<Sum> sums = new ArrayList<>();
        boolean partMissing = false;
        for (String alternative : rules.alternatives(kind, item)) {
            List<Candidate> parts = found.stream()
                    .filter(candidate -> candidate.label().alternative().equals(alternative))
                    .toList();
            if (parts.isEmpty()) {
                continue;
            }
            Set<String> present = parts.stream().map(part -> part.label().component())
                    .collect(java.util.stream.Collectors.toSet());
            if (!present.containsAll(rules.requiredComponents(kind, item, alternative))) {
                partMissing = true;
                continue;
            }
            sum(item, parts).ifPresent(sums::add);
        }
        if (sums.isEmpty()) {
            if (partMissing) {
                problem(Problem.Kind.PART_MISSING, item, "a part of it was not found");
            }
        } else if (disagree(sums)) {
            problem(Problem.Kind.ALTERNATIVES_DIFFER, item, "the printed total and its parts differ");
        } else {
            Sum chosen = sums.getFirst();
            figures.put(item, new ReadFigure(chosen.value(), chosen.previous(), chosen.unitScale(),
                    chosen.from().stream()
                            .map(part -> source(part.row(), part.label().component()))
                            .toList()));
            figureRows.put(item, chosen.from().stream().map(Candidate::row).toList());
        }
    }

    private boolean reportedMalformed(Item item, List<Candidate> found) {
        boolean malformed = found.stream().anyMatch(candidate -> Figures.isMalformed(candidate.row().current())
                || Figures.isMalformed(candidate.row().previous()));
        if (malformed) {
            problem(Problem.Kind.NUMBER, item, "a figure is not a well formed number");
        }
        return malformed;
    }

    /** Empty if any part is unknown for the year asked. */
    private Optional<Sum> sum(Item item, List<Candidate> parts) {
        BigDecimal scale = scale(item, parts.getFirst().row());
        if (scale == null) {
            return Optional.empty();
        }
        // A count is given in the unit its own line names; money keeps the statement's unit.
        BigDecimal factor = item.kind() == Item.Kind.COUNT ? scale : BigDecimal.ONE;
        BigDecimal reportedScale = item.kind() == Item.Kind.COUNT ? BigDecimal.ONE : scale;
        return total(parts, Row::current).map(value -> new Sum(value.multiply(factor),
                total(parts, Row::previous).map(before -> before.multiply(factor)).orElse(null),
                reportedScale, parts));
    }

    private static Optional<BigDecimal> total(List<Candidate> parts, Function<Row, String> year) {
        BigDecimal total = BigDecimal.ZERO;
        for (Candidate part : parts) {
            Optional<BigDecimal> value = Figures.value(year.apply(part.row()));
            if (value.isEmpty()) {
                return Optional.empty();
            }
            total = total.add(value.get());
        }
        return Optional.of(total);
    }

    private BigDecimal scale(Item item, Row row) {
        return switch (item.kind()) {
            case MONEY -> unitScale;
            case PER_SHARE, PERCENT -> BigDecimal.ONE;
            case COUNT -> countScale(item, row);
        };
    }

    private BigDecimal countScale(Item item, Row row) {
        Set<BigDecimal> named = rules.unitsIn(row.label());
        if (named.size() == 1) {
            return named.iterator().next();
        }
        if (named.isEmpty() && row.label().toLowerCase(java.util.Locale.ROOT).matches(".*\\b(nos|in numbers?)\\b.*")) {
            return BigDecimal.ONE;
        }
        problem(Problem.Kind.UNIT, item, "the line does not say the unit of the count");
        return null;
    }

    private boolean disagree(List<Sum> sums) {
        Sum first = sums.getFirst();
        return sums.stream().anyMatch(other -> differ(first.value(), other.value())
                || first.previous() != null && other.previous() != null
                        && differ(first.previous(), other.previous()));
    }

    private boolean differ(BigDecimal one, BigDecimal other) {
        return one.subtract(other).abs().compareTo(rules.layout().sumTolerance()) > 0;
    }

    private void problem(Problem.Kind problem, Item item, String detail) {
        problems.add(new Problem(problem, item, item.code() + ": " + detail));
    }

    private static SourceLine source(Row row, String component) {
        return new SourceLine(row.part(), row.page(), component, row.text(), row.current(), row.previous());
    }
}
