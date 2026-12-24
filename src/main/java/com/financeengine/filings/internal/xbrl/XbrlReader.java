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
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads the annual statements of an XBRL results file, by the tags listed in the mapping resource. */
public final class XbrlReader {

    static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final String MAPPING = "/filings/xbrl/in-capmkt.properties";
    private static final Map<Item, List<String>> TAGS = tags();

    private static final Set<Item> AT_YEAR_END = EnumSet.of(Item.TOTAL_ASSETS, Item.EQUITY,
            Item.MINORITY_INTEREST, Item.TOTAL_LIABILITIES, Item.BORROWINGS_LONG, Item.BORROWINGS_SHORT,
            Item.CASH);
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
        if (yearEnds.isEmpty()) {
            throw new XbrlRejectedException("the file has no annual period");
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
        BigDecimal unitScale = SCALES.get(only(facts, "LevelOfRounding", noScale));
        if (unitScale == null) {
            throw new XbrlRejectedException(noScale);
        }
        return new Heading(isin, basis, unitScale, sha256);
    }

    private static String only(List<XbrlDocument.Fact> facts, String tag, String fault) {
        List<String> values = facts.stream()
                .filter(fact -> fact.tag().equals(tag))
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
        TAGS.forEach((item, tags) -> {
            if (heading.basis() == Basis.STANDALONE && CONSOLIDATED_ONLY.contains(item)) {
                return;
            }
            try {
                if (item == Item.SHARES_OUTSTANDING) {
                    addShares(tags.get(0), tags.get(1), year, figures, sources);
                    return;
                }
                add(item, tags, AT_YEAR_END.contains(item) ? yearEnd : year, heading.unitScale(), figures, sources);
            } catch (IllegalArgumentException e) {
                holds.add(new Hold(Check.MISSING_ITEM, item.code() + " " + e.getMessage()));
            }
        });
        dropEmptyOwnersShare(figures, sources, holds);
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
        String unit = kind == Item.Kind.PER_SHARE ? "iso4217:INR/xbrli:shares" : "iso4217:INR";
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

    private static Map<Item, List<String>> tags() {
        Properties properties = new Properties();
        try (InputStream resource = XbrlReader.class.getResourceAsStream(MAPPING)) {
            properties.load(resource);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<Item, List<String>> tags = new EnumMap<>(Item.class);
        properties.stringPropertyNames().forEach(code -> tags.put(
                Item.ofCode(code).orElseThrow(() -> new IllegalStateException("unknown item " + code)),
                Arrays.stream(properties.getProperty(code).split("[+/]")).map(String::strip).toList()));
        return tags;
    }
}
