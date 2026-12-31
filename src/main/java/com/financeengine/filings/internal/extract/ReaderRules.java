package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The labels and layout distances, as data. */
public final class ReaderRules {

    private static final Pattern NUMBERING = Pattern.compile("^(?:\\(?(?:\\d{1,2}|[a-z]|[ivx]{1,5})[).]\\s*)+");
    private static final Pattern NUMBERING_ANY_CASE =
            Pattern.compile(NUMBERING.pattern(), Pattern.CASE_INSENSITIVE);
    private static final Pattern RUPEES_IN = Pattern.compile(
            "(?:[\u20b9`]|(?<![a-z])(?:rs\\.?|inr|rupees))\\s*in\\s+([a-z0-9',.]+)");
    /** The rupee sign, and the letters it comes out as in some fonts. */
    private static final String RUPEE_SIGN = "(?:\u20b9|`|rs\\.?|[chik](?![a-z]))";
    private static final Pattern IN_RUPEES = Pattern.compile("in " + RUPEE_SIGN);
    private static final Pattern FACE_VALUE_HEADING =
            // The number may be gone, taken for a note number where it stands under that column.
            Pattern.compile(" of face value of " + RUPEE_SIGN + "?(?: ?\\d+)?(?: each)?$");
    private static final Pattern MARKS = Pattern.compile("[\\s*#^@$\u2020:]+$");
    private static final Pattern LAST_BRACKET = Pattern.compile("\\s*\\(([^()]*)\\)$");
    private static final Pattern FORMULA = Pattern.compile("[ivx0-9]+(\\s*[-+]\\s*[ivx0-9]+)+");

    record Label(Set<ReportingKind> kinds, StatementPart part, Item item, String alternative,
            String component, boolean optional, String section, String text) {
    }

    record Section(String name, boolean reset) {
    }

    record Layout(float rowTolerance, float columnTolerance, int minimumColumnFigures, float signGap,
            float headingOverhang, float noteReach, BigDecimal sumTolerance, BigDecimal epsTolerance) {
    }

    private final Map<String, BigDecimal> units = new LinkedHashMap<>();
    private final Map<String, Section> sections = new HashMap<>();
    private final List<Label> labels = new ArrayList<>();
    private final List<String> noteHeadings = new ArrayList<>();
    private final List<String> remarks = new ArrayList<>();
    private final List<String> notTotals = new ArrayList<>();
    private final List<String> interim = new ArrayList<>();
    private final List<String> taxWords = new ArrayList<>();
    private final List<String> blockEnds = new ArrayList<>();
    private final List<String> subheadings = new ArrayList<>();
    private final List<String> expenditureEnds = new ArrayList<>();
    private Layout layout;
    private String version;
    private Pattern unitCaption;
    private Pattern twoUnitWords;

    private ReaderRules() {
    }

    public static ReaderRules load() {
        String labelFile = resource("labels.txt");
        String layoutFile = resource("layout.properties");
        ReaderRules rules = new ReaderRules();
        labelFile.lines()
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .forEach(line -> rules.add(line.split(";")));
        rules.layout = layout(layoutFile);
        rules.version += "-" + hash(labelFile + layoutFile);
        String words = rules.units.keySet().stream().map(Pattern::quote).collect(Collectors.joining("|"));
        rules.unitCaption = Pattern.compile("(?:(?<![a-z])(?:in|rs\\.?|inr)(?![a-z])|[\u20b9`])"
                + "\\s*(?:(?:rs\\.?|inr|[\u20b9`])\\s*)?(?:in\\s+)?(" + words + ")(?![a-z0-9])");
        rules.twoUnitWords = Pattern.compile(
                "(?<![a-z])(?:" + words + ")\\s+(?:of\\s+)?(?:" + words + ")(?![a-z0-9])");
        return rules;
    }

    Layout layout() {
        return layout;
    }

    String version() {
        return version;
    }

    /** The label as compared: without numbering, note marks and known bracketed remarks. */
    String tidy(String label) {
        String text = label.toLowerCase(Locale.ROOT)
                .replaceAll("[\u2010\u2011\u2013]", "-")
                .replace('\u2019', '\'')
                .replaceAll("\\s+", " ")
                .replaceAll("(?<=[a-z]) ?- ?(?=[a-z])", "-")
                .strip();
        text = NUMBERING.matcher(text).replaceFirst("");
        String before;
        do {
            before = text;
            text = MARKS.matcher(text).replaceFirst("");
            text = withoutRemark(text);
        } while (!text.equals(before));
        return text;
    }

    List<Label> labels(ReportingKind kind, StatementPart part, String section, String tidied) {
        return labels.stream()
                .filter(label -> label.part() == part && label.kinds().contains(kind))
                .filter(label -> label.section().equals("-") || label.section().equals(section))
                .filter(label -> label.text().equals(tidied))
                .toList();
    }

    /** The components an alternative cannot do without. */
    Set<String> requiredComponents(ReportingKind kind, Item item, String alternative) {
        return labels.stream()
                .filter(label -> label.item() == item && label.kinds().contains(kind))
                .filter(label -> label.alternative().equals(alternative) && !label.optional())
                .map(Label::component)
                .collect(Collectors.toSet());
    }

    boolean hasOptionalComponents(ReportingKind kind, Item item, String alternative) {
        return labels.stream()
                .anyMatch(label -> label.item() == item && label.kinds().contains(kind)
                        && label.alternative().equals(alternative) && label.optional());
    }

    List<String> alternatives(ReportingKind kind, Item item) {
        return labels.stream()
                .filter(label -> label.item() == item && label.kinds().contains(kind))
                .map(Label::alternative)
                .distinct()
                .toList();
    }

    Optional<Section> section(String tidied) {
        return Optional.ofNullable(sections.get(FACE_VALUE_HEADING.matcher(tidied).replaceFirst("")));
    }

    boolean isTotal(String tidied) {
        return tidied.isEmpty()
                || tidied.matches("total\\b.*") && notTotals.stream().noneMatch(tidied::startsWith);
    }

    boolean isNoteHeading(String word) {
        return noteHeadings.contains(tidy(word));
    }

    /** The scales named in a text, as in "in crore". */
    Set<BigDecimal> unitsIn(String text) {
        Matcher matcher = unitCaption.matcher(text.toLowerCase(Locale.ROOT));
        return matcher.results().map(found -> units.get(found.group(1))).collect(Collectors.toSet());
    }

    /** A caption such as "in hundreds" or "lakh crore", which must not be read as a unit known. */
    boolean hasUnknownUnit(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return twoUnitWords.matcher(lower).find() || RUPEES_IN.matcher(lower).results()
                .anyMatch(found -> !units.containsKey(found.group(1).replaceAll("[.,]+$", "")));
    }

    boolean isInterim(String text) {
        return hasWord(text, interim);
    }

    boolean hasTaxWord(String text) {
        return hasWord(text, taxWords);
    }

    boolean endsBlock(String tidied) {
        return blockEnds.stream().anyMatch(tidied::startsWith);
    }

    /** A line that is no known section but may head one, so the section before it is over. */
    boolean mayHeadAnotherSection(String tidied) {
        return !subheadings.contains(tidied) && tidied.matches(".*(liabilit|\\bcurrent\\b).*");
    }

    /** A bank's profit and its appropriations follow the expenditure and are no part of it. */
    boolean endsExpenditure(String tidied) {
        return hasWord(tidied, expenditureEnds);
    }

    boolean isSubheading(String tidied) {
        return subheadings.contains(tidied);
    }

    boolean startsLowerCase(String label) {
        String text = NUMBERING_ANY_CASE.matcher(label.strip()).replaceFirst("");
        return !text.isEmpty() && Character.isLowerCase(text.charAt(0));
    }

    private static boolean hasWord(String text, List<String> words) {
        String lower = text.toLowerCase(Locale.ROOT);
        return words.stream()
                .anyMatch(word -> lower.matches(".*(?<![a-z])" + Pattern.quote(word) + "(?![a-z]).*"));
    }

    private String withoutRemark(String text) {
        Matcher bracket = LAST_BRACKET.matcher(text);
        if (!bracket.find()) {
            return text;
        }
        String inside = bracket.group(1).strip();
        boolean remark = FORMULA.matcher(inside).matches() || IN_RUPEES.matcher(inside).matches()
                || remarks.stream().anyMatch(inside::startsWith);
        return remark ? text.substring(0, bracket.start()) : text;
    }

    private void add(String[] fields) {
        switch (fields[0]) {
            case "version" -> version = fields[1];
            case "unit" -> units.put(fields[1], new BigDecimal(fields[2]));
            case "note-heading" -> noteHeadings.add(fields[1]);
            case "remark" -> remarks.add(fields[1]);
            case "not-total" -> notTotals.add(fields[1]);
            case "interim" -> interim.add(fields[1]);
            case "tax-word" -> taxWords.add(fields[1]);
            case "block-end" -> blockEnds.add(fields[1]);
            case "subheading" -> subheadings.add(fields[1]);
            case "expenditure-end" -> expenditureEnds.add(fields[1]);
            case "section" -> sections.put(fields[2], new Section(fields[1], fields.length > 3));
            case "label" -> labels.add(label(fields));
            default -> throw new IllegalStateException("Unknown rule " + fields[0]);
        }
    }

    private static Label label(String[] fields) {
        Set<ReportingKind> kinds = Arrays.stream(fields[1].split(","))
                .map(ReportingKind::valueOf)
                .collect(Collectors.toSet());
        StatementPart part = fields[2].equals("BS") ? StatementPart.BALANCE_SHEET : StatementPart.PROFIT_AND_LOSS;
        boolean optional = fields[5].endsWith("?");
        return new Label(kinds, part, Item.valueOf(fields[3]), fields[4], fields[5].replace("?", ""),
                optional, fields[6], fields[7]);
    }

    private static Layout layout(String file) {
        Properties set = new Properties();
        try {
            set.load(new StringReader(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Layout(
                Float.parseFloat(set.getProperty("row-tolerance")),
                Float.parseFloat(set.getProperty("column-tolerance")),
                Integer.parseInt(set.getProperty("minimum-column-figures")),
                Float.parseFloat(set.getProperty("sign-gap")),
                Float.parseFloat(set.getProperty("heading-overhang")),
                Float.parseFloat(set.getProperty("note-reach")),
                new BigDecimal(set.getProperty("sum-tolerance")),
                new BigDecimal(set.getProperty("eps-tolerance")));
    }

    private static String resource(String name) {
        try (InputStream file = ReaderRules.class.getResourceAsStream("/filings/extract/" + name)) {
            // Line endings differ between checkouts and must not change the version.
            return new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String hash(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
