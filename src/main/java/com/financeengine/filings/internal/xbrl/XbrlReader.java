package com.financeengine.filings.internal.xbrl;

import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Check;
import com.financeengine.filings.internal.statement.Hold;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.SheetFigure;
import com.financeengine.filings.internal.statement.SheetStatement;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads the annual statements of an XBRL results file, by the tags listed in the mapping resource. */
public final class XbrlReader {

    static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final String MAPPING = "/filings/xbrl/in-capmkt.properties";
    private static final Map<Item, List<Choice>> TAGS = tags();
    private static final String BANK_OWNERS_TAG =
            "ProfitLossAfterTaxesMinorityInterestAndShareOfProfitLossOfAssociates";
    private static final BigDecimal EPS_TOLERANCE = new BigDecimal("0.02");
    private static final BigDecimal RATIO_TOLERANCE = new BigDecimal("0.25");
    // In units of the reported scale, as in the statement checks.
    private static final BigDecimal BALANCE_TOLERANCE = BigDecimal.valueOf(2);

    private static final Set<Item> AT_YEAR_END = EnumSet.of(Item.TOTAL_ASSETS, Item.EQUITY,
            Item.MINORITY_INTEREST, Item.TOTAL_LIABILITIES, Item.BORROWINGS_LONG, Item.BORROWINGS_SHORT,
            Item.CASH, Item.ADVANCES);
    // A standalone filing has no other owners; a zero there is a placeholder.
    private static final Set<Item> CONSOLIDATED_ONLY = EnumSet.of(Item.PROFIT_OWNERS, Item.MINORITY_INTEREST);
    private static final Map<String, BigDecimal> SCALES = Map.of(
            "Actual", BigDecimal.ONE,
            "Thousands", BigDecimal.valueOf(1_000),
            "Lakhs", BigDecimal.valueOf(100_000),
            "Millions", BigDecimal.valueOf(1_000_000),
            "Crores", BigDecimal.valueOf(10_000_000),
            "Billions", BigDecimal.valueOf(1_000_000_000));
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    // No exponent or separators, and short enough that no enormous number can be made.
    private static final Pattern VALUE = Pattern.compile("-?[0-9]{1,20}(\\.[0-9]{1,10})?");

    private XbrlReader() {
    }

    /** One way to make up an item from the file's tags. */
    private record Choice(List<String> tags, boolean needsAll) {

        boolean isIn(List<XbrlDocument.Fact> facts) {
            Predicate<String> present = tag -> facts.stream().anyMatch(fact -> fact.tag().equals(tag));
            return needsAll ? tags.stream().allMatch(present) : tags.stream().anyMatch(present);
        }
    }

    private record Heading(String isin, Basis basis, BigDecimal unitScale, String sha256) {
    }

    /**
     * @param file left open
     * @return one statement for each year the file covers, oldest first
     * @throws XbrlRejectedException if the file cannot be taken at all
     */
    public static List<XbrlStatement> read(InputStream file) throws IOException {
        byte[] bytes = file.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new XbrlRejectedException("the file is larger than " + MAX_BYTES + " bytes");
        }
        XbrlDocument document = XbrlDocument.parse(bytes);
        List<LocalDate> yearEnds = document.contexts().values().stream()
                .filter(XbrlDocument.Period::isYear)
                .map(XbrlDocument.Period::end)
                .distinct()
                .sorted()
                .toList();
        if (document.hasNoFigures()) {
            throw new XbrlRejectedException("the file uses no supported taxonomy");
        }
        if (yearEnds.isEmpty()) {
            throw new XbrlRejectedException(document.usesUndeclaredContexts()
                    ? "the file uses contexts that it never declares"
                    : "the file has no annual period");
        }
        Heading heading = heading(document.facts(), sha256(bytes));
        return yearEnds.stream().map(end -> statement(document, heading, end)).toList();
    }

    private static Heading heading(List<XbrlDocument.Fact> facts, String sha256) {
        String isin = only(facts, "ISIN", "the file does not name one ISIN");
        if (!ISIN.matcher(isin).matches()) {
            throw new XbrlRejectedException("the file does not name one ISIN");
        }
        String fault = "the file does not say standalone or consolidated";
        Basis basis = switch (only(facts, "NatureOfReportStandaloneConsolidated", fault)) {
            case "Standalone" -> Basis.STANDALONE;
            case "Consolidated" -> Basis.CONSOLIDATED;
            default -> throw new XbrlRejectedException(fault);
        };
        if (!"INR".equals(only(facts, "DescriptionOfPresentationCurrency", "the file is not presented in INR"))) {
            throw new XbrlRejectedException("the file is not presented in INR");
        }
        String noScale = "the file does not give a known level of rounding";
        BigDecimal unitScale = SCALES.get(only(facts,
                Set.of("LevelOfRounding", "LevelOfRoundingUsedInFinancialStatements"), noScale));
        if (unitScale == null) {
            throw new XbrlRejectedException(noScale);
        }
        return new Heading(isin, basis, unitScale, sha256);
    }

    private static String only(List<XbrlDocument.Fact> facts, String tag, String fault) {
        return only(facts, Set.of(tag), fault);
    }

    private static String only(List<XbrlDocument.Fact> facts, Set<String> tags, String fault) {
        List<String> values = facts.stream()
                .filter(fact -> tags.contains(fact.tag()))
                .map(XbrlDocument.Fact::value)
                .distinct()
                .toList();
        if (values.size() != 1) {
            throw new XbrlRejectedException(fault);
        }
        return values.get(0);
    }

    private static XbrlStatement statement(XbrlDocument document, Heading heading, LocalDate end) {
        List<XbrlDocument.Fact> year = document.facts().stream()
                .filter(fact -> {
                    XbrlDocument.Period period = document.contexts().get(fact.context());
                    return period.isYear() && period.end().equals(end);
                })
                .toList();
        List<XbrlDocument.Fact> yearEnd = document.facts().stream()
                .filter(fact -> {
                    XbrlDocument.Period period = document.contexts().get(fact.context());
                    return period.start() == null && period.end().equals(end);
                })
                .toList();
        Map<Item, SheetFigure> figures = new EnumMap<>(Item.class);
        Map<Item, XbrlSource> sources = new EnumMap<>(Item.class);
        List<Hold> holds = new ArrayList<>();
        Set<Item> summed = EnumSet.noneOf(Item.class);
        TAGS.forEach((item, choices) -> {
            if (heading.basis() == Basis.STANDALONE && CONSOLIDATED_ONLY.contains(item)) {
                return;
            }
            try {
                if (item == Item.SHARES_OUTSTANDING) {
                    List<String> tags = choices.get(0).tags();
                    addShares(tags.get(0), tags.get(1), year, figures, sources);
                    return;
                }
                List<XbrlDocument.Fact> facts = AT_YEAR_END.contains(item) ? yearEnd : year;
                Optional<Choice> choice = choices.stream().filter(one -> one.isIn(facts)).findFirst();
                if (choice.isEmpty()) {
                    return;
                }
                if (item.kind() == Item.Kind.PERCENT) {
                    addPercent(item, choice.get().tags().get(0), year, yearEnd, figures, sources, holds);
                    return;
                }
                add(item, choice.get().tags(), facts, heading.unitScale(), figures, sources);
                if (choice.get().needsAll()) {
                    summed.add(item);
                }
            } catch (IllegalArgumentException e) {
                holds.add(new Hold(Check.MISSING_ITEM, item.code() + " " + e.getMessage()));
            }
        });
        dropEmptyOwnersShare(figures, sources, holds);
        dropUnprovenOwnersShare(heading.unitScale(), figures, sources, holds);
        dropUnbalancedSums(summed, figures, sources, holds);
        return new XbrlStatement(new SheetStatement(heading.isin(), end, heading.basis(), audited(year),
                heading.unitScale(), heading.sha256(), null, figures), sources, holds);
    }

    /** @throws IllegalArgumentException if a value cannot be taken without guessing */
    private static void add(Item item, List<String> tags, List<XbrlDocument.Fact> facts, BigDecimal unitScale,
            Map<Item, SheetFigure> figures, Map<Item, XbrlSource> sources) {
        BigDecimal total = null;
        List<String> usedTags = new ArrayList<>();
        List<String> usedContexts = new ArrayList<>();
        for (String tag : tags) {
            List<XbrlDocument.Fact> found = facts.stream().filter(fact -> fact.tag().equals(tag)).toList();
            if (found.isEmpty()) {
                continue;
            }
            BigDecimal value = single(item.kind(), found);
            total = total == null ? value : total.add(value);
            usedTags.add(tag);
            String context = found.get(0).context();
            if (!usedContexts.contains(context)) {
                usedContexts.add(context);
            }
        }
        if (total == null) {
            return;
        }
        BigDecimal reported = item.kind() == Item.Kind.MONEY ? total.divide(unitScale) : total;
        figures.put(item, new SheetFigure(reported, 0));
        sources.put(item, new XbrlSource(String.join(" + ", usedTags), String.join(" + ", usedContexts)));
    }

    /**
     * An NPA ratio, filed as a fraction. Zero is what an unfilled field says.
     *
     * @throws IllegalArgumentException if a value cannot be taken without guessing
     */
    private static void addPercent(Item item, String tag, List<XbrlDocument.Fact> year,
            List<XbrlDocument.Fact> yearEnd, Map<Item, SheetFigure> figures, Map<Item, XbrlSource> sources,
            List<Hold> holds) {
        List<XbrlDocument.Fact> found = year.stream().filter(fact -> fact.tag().equals(tag)).toList();
        if (found.stream().allMatch(fact -> isZero(fact.value()))) {
            return;
        }
        BigDecimal fraction = single(item.kind(), found);
        if (fraction.signum() < 0 || fraction.compareTo(BigDecimal.ONE) >= 0
                || contradictsAmounts(item, fraction, year, yearEnd)) {
            holds.add(new Hold(Check.MISSING_ITEM, item.code() + " is in doubt"));
            return;
        }
        figures.put(item, new SheetFigure(fraction.movePointRight(2), 0));
        sources.put(item, new XbrlSource(tag, found.get(0).context()));
    }

    private static boolean isZero(String value) {
        return VALUE.matcher(value).matches() && new BigDecimal(value).signum() == 0;
    }

    // Some filers may write a percentage where a fraction belongs; only the amounts beside it tell.
    private static boolean contradictsAmounts(Item item, BigDecimal fraction, List<XbrlDocument.Fact> year,
            List<XbrlDocument.Fact> yearEnd) {
        boolean gross = item == Item.GROSS_NPA_PERCENT;
        String amountTag = gross ? "GrossNonPerformingAssets" : "NonPerformingAssets";
        List<XbrlDocument.Fact> amounts = year.stream().filter(fact -> fact.tag().equals(amountTag)).toList();
        List<XbrlDocument.Fact> advances = yearEnd.stream().filter(fact -> fact.tag().equals("Advances")).toList();
        if (amounts.isEmpty() || advances.isEmpty()) {
            return true;
        }
        BigDecimal amount = single(Item.Kind.MONEY, amounts);
        // Advances are given net of provisions; the gross ratio is over about that plus the bad loans.
        BigDecimal base = single(Item.Kind.MONEY, advances).add(gross ? amount : BigDecimal.ZERO);
        if (amount.signum() <= 0 || base.signum() <= 0) {
            return true;
        }
        return amount.subtract(fraction.multiply(base)).abs()
                .compareTo(fraction.multiply(base).multiply(RATIO_TOLERANCE)) > 0;
    }

    /**
     * Paid-up capital divided by face value, both of one context. Unknown unless that is a
     * positive whole number.
     *
     * @throws IllegalArgumentException if either value cannot be taken without guessing
     */
    private static void addShares(String paidUpTag, String faceValueTag, List<XbrlDocument.Fact> year,
            Map<Item, SheetFigure> figures, Map<Item, XbrlSource> sources) {
        List<XbrlDocument.Fact> paidUp = year.stream().filter(fact -> fact.tag().equals(paidUpTag)).toList();
        List<XbrlDocument.Fact> faceValue = year.stream().filter(fact -> fact.tag().equals(faceValueTag)).toList();
        if (paidUp.isEmpty() || faceValue.isEmpty()) {
            return;
        }
        BigDecimal capital = single(Item.Kind.MONEY, paidUp);
        BigDecimal perShare = single(Item.Kind.PER_SHARE, faceValue);
        Set<String> faceValueContexts = faceValue.stream()
                .map(XbrlDocument.Fact::context)
                .collect(Collectors.toSet());
        Optional<String> shared = paidUp.stream()
                .map(XbrlDocument.Fact::context)
                .filter(faceValueContexts::contains)
                .findFirst();
        if (shared.isEmpty() || capital.signum() <= 0 || perShare.signum() <= 0
                || capital.remainder(perShare).signum() != 0) {
            return;
        }
        figures.put(Item.SHARES_OUTSTANDING, new SheetFigure(capital.divide(perShare), 0));
        sources.put(Item.SHARES_OUTSTANDING, new XbrlSource(paidUpTag + " / " + faceValueTag, shared.get()));
    }

    private static BigDecimal single(Item.Kind kind, List<XbrlDocument.Fact> found) {
        String unit = switch (kind) {
            case PER_SHARE -> "iso4217:INR/xbrli:shares";
            case PERCENT -> "xbrli:pure";
            default -> "iso4217:INR";
        };
        BigDecimal single = null;
        for (XbrlDocument.Fact fact : found) {
            if (!unit.equals(fact.unit())) {
                throw new IllegalArgumentException("is not in the expected unit");
            }
            if (!VALUE.matcher(fact.value()).matches()) {
                throw new IllegalArgumentException("is not a plain number");
            }
            BigDecimal value = new BigDecimal(fact.value());
            if (single != null && single.compareTo(value) != 0) {
                throw new IllegalArgumentException("has more than one value");
            }
            single = value;
        }
        return single;
    }

    // Some filings leave the split of the profit blank by writing zero.
    private static void dropEmptyOwnersShare(Map<Item, SheetFigure> figures, Map<Item, XbrlSource> sources,
            List<Hold> holds) {
        SheetFigure owners = figures.get(Item.PROFIT_OWNERS);
        SheetFigure profit = figures.get(Item.PROFIT_AFTER_TAX);
        if (owners != null && profit != null && owners.value().signum() == 0 && profit.value().signum() != 0) {
            figures.remove(Item.PROFIT_OWNERS);
            sources.remove(Item.PROFIT_OWNERS);
            holds.add(new Hold(Check.MISSING_ITEM, "profit_owners is zero while profit_after_tax is not"));
        }
    }

    // A bank's line for the owners' profit is not filled the same way by every bank.
    private static void dropUnprovenOwnersShare(BigDecimal unitScale, Map<Item, SheetFigure> figures,
            Map<Item, XbrlSource> sources, List<Hold> holds) {
        XbrlSource source = sources.get(Item.PROFIT_OWNERS);
        if (source == null || !source.tag().equals(BANK_OWNERS_TAG)) {
            return;
        }
        SheetFigure eps = figures.get(Item.EPS_BASIC);
        SheetFigure shares = figures.get(Item.SHARES_OUTSTANDING);
        BigDecimal rupees = figures.get(Item.PROFIT_OWNERS).value().multiply(unitScale);
        if (eps == null || shares == null || eps.value().multiply(shares.value()).subtract(rupees).abs()
                .compareTo(rupees.abs().multiply(EPS_TOLERANCE)) > 0) {
            figures.remove(Item.PROFIT_OWNERS);
            sources.remove(Item.PROFIT_OWNERS);
            holds.add(new Hold(Check.MISSING_ITEM, "profit_owners does not agree with earnings per share"));
        }
    }

    // Totals added up here are kept only if the assets bear them out.
    private static void dropUnbalancedSums(Set<Item> summed, Map<Item, SheetFigure> figures,
            Map<Item, XbrlSource> sources, List<Hold> holds) {
        Set<Item> totals = EnumSet.of(Item.EQUITY, Item.TOTAL_LIABILITIES);
        totals.retainAll(summed);
        if (totals.isEmpty() || balances(figures)) {
            return;
        }
        figures.keySet().removeAll(totals);
        sources.keySet().removeAll(totals);
        holds.add(new Hold(Check.BALANCE_SHEET, "total_assets does not bear out the sums of equity and liabilities"));
    }

    private static boolean balances(Map<Item, SheetFigure> figures) {
        SheetFigure assets = figures.get(Item.TOTAL_ASSETS);
        SheetFigure equity = figures.get(Item.EQUITY);
        SheetFigure liabilities = figures.get(Item.TOTAL_LIABILITIES);
        if (assets == null || equity == null || liabilities == null) {
            return false;
        }
        SheetFigure minority = figures.get(Item.MINORITY_INTEREST);
        BigDecimal sum = equity.value().add(liabilities.value())
                .add(minority == null ? BigDecimal.ZERO : minority.value());
        return assets.value().subtract(sum).abs().compareTo(BALANCE_TOLERANCE) <= 0;
    }

    /** Null if the file does not clearly say. */
    private static Boolean audited(List<XbrlDocument.Fact> year) {
        List<String> said = year.stream()
                .filter(fact -> fact.tag().equals("WhetherResultsAreAuditedOrUnaudited"))
                .map(XbrlDocument.Fact::value)
                .distinct()
                .toList();
        if (said.equals(List.of("Audited"))) {
            return Boolean.TRUE;
        }
        return said.equals(List.of("Unaudited")) ? Boolean.FALSE : null;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<Item, List<Choice>> tags() {
        Properties properties = new Properties();
        try (InputStream resource = XbrlReader.class.getResourceAsStream(MAPPING)) {
            properties.load(resource);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<Item, List<Choice>> tags = new EnumMap<>(Item.class);
        properties.stringPropertyNames().forEach(code -> tags.put(
                Item.ofCode(code).orElseThrow(() -> new IllegalStateException("unknown item " + code)),
                Arrays.stream(properties.getProperty(code).split("[|]")).map(XbrlReader::choice).toList()));
        return tags;
    }

    private static Choice choice(String text) {
        return new Choice(Arrays.stream(text.split("[+&/]")).map(String::strip).toList(), text.contains("&"));
    }
}
