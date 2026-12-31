package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.PageRules;
import com.financeengine.filings.internal.pdf.PageTitles;
import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads one statement's figures from its chosen pages, twice. */
public final class StatementReader {

    /** The report's title and a page number, and nothing else. The year is never the number. */
    private static final Pattern REPORT_FOOTER = Pattern.compile(
            "(?:(\\d{1,4}) )?(?:integrated )?annual report (?:19|20)\\d\\d(?:[-\u2013](?:19|20)?\\d\\d)?(?: (\\d{1,4}))?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPANY_FORM = Pattern.compile("\\b(limited|ltd|llc|llp|inc|gmbh|plc)\\b");
    private static final Pattern PAGE_NUMBER = Pattern.compile("^(\\d{1,4}) | (\\d{1,4})$");
    private static final int FOOTER_LINES = 3;

    private final ReaderRules rules;
    private final PositionalRows positional;
    private final FileOrderRows fileOrder;
    private final Spreads spreads;

    public StatementReader(ReaderRules rules) {
        this.rules = rules;
        this.positional = new PositionalRows(rules);
        this.fileOrder = new FileOrderRows(rules);
        this.spreads = new Spreads(rules, positional::text);
    }

    /** One of the two readings. A null unit means nothing was read, for the reason given. */
    private record Attempt(BigDecimal unitScale, List<Row> rows, Matching.Result matched, Problem failure) {

        static Attempt failed(Problem.Kind kind, String detail) {
            return new Attempt(null, List.of(), new Matching.Result(Map.of(), Map.of(), List.of(), List.of()),
                    new Problem(kind, null, detail));
        }
    }

    /**
     * @param company the name of the company whose report this is
     * @param pages of the requested basis, in page order
     */
    public Reading read(ReportingKind kind, LocalDate periodEnd, String company, List<PageText> pages) {
        // The first reading takes the two columns of a spread as two pages.
        List<PageText> columns = pages.stream().flatMap(page -> spreads.columns(page).stream()).toList();
        Attempt first = attempt(kind, columns, positional::text, page -> positional.read(page, periodEnd));
        if (first.failure() != null) {
            return nothing(first.failure());
        }
        Optional<PageText> foreign = firstNotShownToBe(company, columns);
        if (foreign.isPresent()) {
            return nothing(new Problem(Problem.Kind.ENTITY, null, "page " + foreign.get().number()
                    + ": not shown to be a statement of the company"));
        }
        Attempt second = attempt(kind, pages, PageText::fileLines, page -> fileOrder.read(page, periodEnd));
        Map<Item, ReadFigure> figures = first.matched().figures();
        List<Problem> problems = new ArrayList<>(first.matched().problems());
        Set<Item> agreed = compare(first, second, problems);
        SectionSums.Result sums = SectionSums.check(rules, first.rows());
        problems.addAll(sums.problems());
        checkShares(first.unitScale(), figures, problems);
        Set<Item> summed = first.matched().figureRows().entrySet().stream()
                .filter(entry -> sums.witnessed().containsAll(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Item.class)));
        return new Reading(rules.version(), first.unitScale(), figures, agreed, summed, problems,
                first.matched().unmatched());
    }

    private Reading nothing(Problem why) {
        return new Reading(rules.version(), null, Map.of(), Set.of(), Set.of(), List.of(why), List.of());
    }

    /**
     * A page is the company's by its own title or footer, by carrying on the page before, or by the
     * footer facing it on the page that carries it on.
     */
    private Optional<PageText> firstNotShownToBe(String company, List<PageText> pages) {
        PageTitles titles = new PageTitles(PageRules.DEFAULTS, company);
        PageText before = null;
        Set<Basis> basis = Set.of();
        for (int index = 0; index < pages.size(); index++) {
            PageText page = pages.get(index);
            if (before == null || !carriesOn(titles, before, page, basis)) {
                List<String> lines = positional.text(page);
                basis = titles.basis(lines, page.part());
                if (!titles.isCompanys(lines, page.part()) && !(index + 1 < pages.size()
                        && isShownByFacingFooter(titles, company, page, pages.get(index + 1), basis))) {
                    return Optional.of(page);
                }
            }
            before = page;
        }
        return Optional.empty();
    }

    private boolean carriesOn(PageTitles titles, PageText before, PageText page, Set<Basis> basis) {
        // Two of the same number are the two sides of a spread.
        return before.part() == page.part()
                && (before.number() + 1 == page.number() || before.number() == page.number())
                && titles.isContinuation(positional.text(page), basis);
    }

    /**
     * Some reports name the company on one side of a spread only. The other side then counts if it
     * ends in the report's own footer, and the page carrying it on has the company's footer with the
     * next page number. Its titles are checked as if that footer were its own.
     */
    private boolean isShownByFacingFooter(PageTitles titles, String company, PageText page, PageText next,
            Set<Basis> basis) {
        List<String> lines = positional.text(page);
        OptionalInt number = footer(lines).stream()
                .map(StatementReader::reportPageNumber)
                .flatMapToInt(OptionalInt::stream)
                .findFirst();
        if (number.isEmpty() || !carriesOn(titles, page, next, basis)
                || Stream.concat(footer(lines).stream(), footer(positional.text(next)).stream())
                        .anyMatch(line -> namesAnother(line, company))) {
            return false;
        }
        return footer(positional.text(next)).stream()
                .filter(line -> pageNumber(line).equals(OptionalInt.of(number.getAsInt() + 1)))
                .anyMatch(line -> titles.isCompanys(
                        Stream.concat(lines.stream(), Stream.of(line)).toList(), page.part()));
    }

    private static List<String> footer(List<String> lines) {
        return lines.subList(Math.max(0, lines.size() - FOOTER_LINES), lines.size());
    }

    private static OptionalInt reportPageNumber(String line) {
        Matcher found = REPORT_FOOTER.matcher(line.strip());
        if (!found.matches() || (found.group(1) == null) == (found.group(2) == null)) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Integer.parseInt(found.group(1) != null ? found.group(1) : found.group(2)));
    }

    /** A company's name that is not this one. A line that signs "for" someone is no footer. */
    private static boolean namesAnother(String line, String company) {
        String name = plainName(line);
        return !name.startsWith("for ") && COMPANY_FORM.matcher(name).find() && !name.equals(plainName(company));
    }

    private static String plainName(String line) {
        String text = line.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ").strip();
        return PAGE_NUMBER.matcher(text).replaceAll("")
                .replaceAll("\\bltd\\b\\.?", "limited")
                .replaceAll("[.,]+$", "");
    }

    /** At the start or the end of the line, not both. */
    private static OptionalInt pageNumber(String line) {
        List<MatchResult> found = PAGE_NUMBER.matcher(line.strip()).results().toList();
        if (found.size() != 1) {
            return OptionalInt.empty();
        }
        MatchResult one = found.getFirst();
        return OptionalInt.of(Integer.parseInt(one.group(1) != null ? one.group(1) : one.group(2)));
    }

    private Attempt attempt(ReportingKind kind, List<PageText> pages, Function<PageText, List<String>> text,
            Function<PageText, Optional<List<Row>>> read) {
        if (pages.stream().anyMatch(page -> text.apply(page).stream()
                .anyMatch(line -> !isShareCount(line) && rules.hasUnknownUnit(line)))) {
            return Attempt.failed(Problem.Kind.UNIT, "a unit caption is not recognised");
        }
        Optional<BigDecimal> unit = unit(pages, text);
        if (unit.isEmpty()) {
            return Attempt.failed(Problem.Kind.UNIT, "no one unit is named for every statement");
        }
        List<Row> rows = new ArrayList<>();
        for (PageText page : pages) {
            Optional<List<Row>> found = read.apply(page);
            if (found.isEmpty()) {
                return Attempt.failed(Problem.Kind.YEAR_HEADING,
                        "page " + page.number() + ": no clear column headings for the two years");
            }
            if (isForPartOfAYear(found.get())) {
                return Attempt.failed(Problem.Kind.YEAR_HEADING,
                        "page " + page.number() + ": the columns are for part of a year");
            }
            rows.addAll(found.get());
        }
        return new Attempt(unit.get(), rows, Matching.match(rules, kind, unit.get(), rows), null);
    }

    /** Said by a column heading, or by any line that tells what period ended. */
    private boolean isForPartOfAYear(List<Row> rows) {
        boolean heading = rows.stream()
                .takeWhile(row -> !row.hasFigures())
                .anyMatch(row -> rules.isInterim(row.text()));
        return heading || rows.stream().anyMatch(row -> rules.isInterim(row.text())
                && row.text().toLowerCase(java.util.Locale.ROOT).matches(".*\\b(ended|ending)\\b.*"));
    }

    /** Each statement must name exactly one unit, and both the same. */
    private Optional<BigDecimal> unit(List<PageText> pages, Function<PageText, List<String>> text) {
        Map<StatementPart, Set<BigDecimal>> named = new EnumMap<>(StatementPart.class);
        for (PageText page : pages) {
            Set<BigDecimal> units = named.computeIfAbsent(page.part(), part -> new java.util.TreeSet<>());
            text.apply(page).stream()
                    .filter(line -> !isShareCount(line))
                    .forEach(line -> units.addAll(rules.unitsIn(line)));
        }
        Set<BigDecimal> all = new java.util.TreeSet<>();
        named.values().forEach(all::addAll);
        boolean clear = all.size() == 1 && named.values().stream().allMatch(units -> units.size() == 1);
        return clear ? Optional.of(all.iterator().next()) : Optional.empty();
    }

    /** A count of shares has its own unit. A caption only mentioning shares ends in no figure. */
    private static boolean isShareCount(String line) {
        return line.toLowerCase(java.util.Locale.ROOT).contains("shares")
                && Figures.isNumeric(line.substring(line.lastIndexOf(' ') + 1));
    }

    private Set<Item> compare(Attempt first, Attempt second, List<Problem> problems) {
        Set<Item> agreed = EnumSet.noneOf(Item.class);
        if (second.failure() != null) {
            problems.add(new Problem(Problem.Kind.READINGS_DIFFER, null,
                    "the second reading failed: " + second.failure().detail()));
            return agreed;
        }
        boolean sameUnit = first.unitScale().compareTo(second.unitScale()) == 0;
        for (Item item : Item.values()) {
            ReadFigure one = first.matched().figures().get(item);
            ReadFigure other = second.matched().figures().get(item);
            if (one == null && other == null) {
                continue;
            }
            if (sameUnit && one != null && other != null && same(one.value(), other.value())
                    && same(one.previous(), other.previous())) {
                agreed.add(item);
            } else {
                problems.add(new Problem(Problem.Kind.READINGS_DIFFER, item,
                        item.code() + ": the two readings differ"));
            }
        }
        return agreed;
    }

    private static boolean same(BigDecimal one, BigDecimal other) {
        return one == null ? other == null : other != null && one.compareTo(other) == 0;
    }

    /** Earnings per share times shares should be near the profit; if not, a unit is likely wrong. */
    private void checkShares(BigDecimal unitScale, Map<Item, ReadFigure> figures, List<Problem> problems) {
        ReadFigure shares = figures.get(Item.SHARES_OUTSTANDING);
        ReadFigure profit = figures.getOrDefault(Item.PROFIT_OWNERS, figures.get(Item.PROFIT_AFTER_TAX));
        if (shares == null || profit == null) {
            return;
        }
        BigDecimal rupees = profit.value().multiply(unitScale);
        BigDecimal allowed = rupees.abs().multiply(rules.layout().epsTolerance());
        for (Item item : List.of(Item.EPS_BASIC, Item.EPS_DILUTED)) {
            ReadFigure eps = figures.get(item);
            if (eps != null && eps.value().multiply(shares.value()).subtract(rupees).abs().compareTo(allowed) > 0) {
                problems.add(new Problem(Problem.Kind.EPS_SHARES, item,
                        item.code() + " times the shares is not within 10% of the profit"));
            }
        }
    }
}
