package com.financeengine.research.internal.explain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a reply must be to be kept: the asked shape, plain text, and no number that was not sent
 * with the same sign and unit. It allows only what it can read, and rejects when unsure.
 */
final class ReplyCheck {

    static final int MOST_PARAGRAPHS = 5;
    static final int LONGEST_TEXT = 4000;

    private static final Pattern MARKUP =
            Pattern.compile("(?i)://|www\\.|[<>`#*\\[\\]{}|]|\\p{Cc}");
    // no other spaces, invisible characters, numerals, dashes or brackets
    private static final Pattern READABLE =
            Pattern.compile("[A-Za-z0-9 \\n.,;:!?'\"%₹&\\-’‘“”]*");
    private static final Pattern SPLIT_DIGITS = Pattern.compile("\\d[ '’]+\\d");
    private static final Pattern ORDINARY_ONE =
            Pattern.compile("(?i)\\bone of (?=(the|these|those|its|them)\\b)");
    private static final Pattern NUMBER_WORD = Pattern.compile("(?i)\\b(zero|nil|one|couple"
            + "|(two|three|four|five|six|seven|eight|nine|eleven|twelv|thirt|fift|twent)\\w*"
            + "|forty|forties|ten|tens|tenths?|thirds?|quarter\\w*|half|halv\\w*|\\w*fold"
            + "|doubl\\w*|tripl\\w*|trebl\\w*|quadrupl\\w*|quintupl\\w*|twice|thrice"
            + "|hundred\\w*|thousand\\w*|lakhs?|lacs?|millions?|billions?|trillions?|dozens?)\\b");
    private static final Pattern SCALE =
            Pattern.compile("(?i)\\b(mm|mn|bn|tn|cr|bps|basis|grand)\\b");
    // a dash joins two words, or is the sign directly before a number
    private static final Pattern STRAY_DASH = Pattern.compile(
            "-(?<![A-Za-z]-(?=[A-Za-z]))(?<!(?:^|[ \\n₹])-(?=₹?\\d))");
    private static final Pattern SIGN_IN_WORDS =
            Pattern.compile("(?i)\\b(minus|negative)\\s+(of\\s+)?(₹|rs\\.?|inr)?\\s*\\d");

    // with any punctuation stuck to its front, so that ".5" is not read as 5
    private static final Pattern DIGITS = Pattern.compile("[.,]*\\d(?:[\\d.,]*\\d)?");
    private static final Pattern WELL_FORMED = Pattern.compile(
            "(?:0|[1-9]\\d*|[1-9]\\d{0,2}(?:,\\d{3})+|[1-9]\\d?(?:,\\d{2})*,\\d{3})(?:\\.\\d+)?");
    private static final Pattern CURRENCY_BEFORE =
            Pattern.compile("(?i)(₹|\\brs\\.?) ?-?$");
    private static final Pattern SIGN_BEFORE = Pattern.compile("-₹?$");
    private static final Pattern LOSS_BEFORE =
            Pattern.compile("(?i)\\bloss(es)? of\\s*(₹|rs\\.?|inr)?\\s*$");
    private static final Pattern YEAR_BEFORE =
            Pattern.compile("(?i)\\b(in|during|for|ended|ending|year|march)\\s+$");
    // All that may stand next to a number in a reply. What follows comes after its own unit.
    private static final Pattern MAY_FOLLOW = Pattern.compile("(?i)^([.,;:!?](?= |$)| (and|in|for"
            + "|on|with|while|but|is|was|compared|which|out of|to|or|as|the)\\b)");
    private static final Pattern MAY_PRECEDE = Pattern.compile("(?i)(^|[.!?] |\\b(was|is|were|are"
            + "|of|at|to|from|and|or|but|while|with|in|for|on|during|ended|ending|year|march|out of"
            + "|a|score|scored|scores|scoring|equity|revenue|profit|cover|overall) )$");
    // the sign and the money mark that belong to the number itself
    private static final Pattern OWN_PREFIX = Pattern.compile("(?i)-?(₹|\\bRs\\.? )?-?$");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?]$");

    private static final Pattern UNIT_WORD = Pattern.compile(
            "(?i)%|\\b(percent|per cent|percentage points?|crores?|rupees?|times|paise|paisa|x)\\b");

    private enum Unit {
        PLAIN(""),
        PERCENT("\\s?%|\\s+(percent|per cent)\\b"),
        CRORE("\\s+crores?\\b(\\s+(of\\s+)?rupees\\b)?"),
        RUPEES("\\s+rupees?\\b"),
        TIMES("x\\b|\\s+times\\b");

        private final Pattern after;

        Unit(String after) {
            this.after = Pattern.compile("(?i)^(" + after + ")");
        }
    }

    /** A number as it may be repeated: its size, sign and unit together. */
    private record Given(BigDecimal value, boolean negative, Unit unit) {

        Given asNegative() {
            return new Given(value, true, unit);
        }
    }

    /** One number as found, with the text around it. */
    private record Found(Given given, String before, int start, int end) {
    }

    private ReplyCheck() {
    }

    /** The paragraphs as one plain text. */
    static String text(String reply, FactsText sent) {
        List<String> paragraphs = paragraphs(reply);
        String text = String.join("\n\n", paragraphs);
        if (text.length() > LONGEST_TEXT) {
            throw new ReplyRejectedException("it is too long");
        }
        if (paragraphs.stream().anyMatch(paragraph -> MARKUP.matcher(paragraph).find())) {
            throw new ReplyRejectedException("it has a link or markup");
        }
        paragraphs.forEach(paragraph -> requireSentNumbers(paragraph, sent));
        return text;
    }

    private static List<String> paragraphs(String reply) {
        JsonNode root;
        try {
            root = JsonMapper.shared().readTree(reply);
        } catch (JacksonException e) {
            throw new ReplyRejectedException("it is not JSON");
        }
        JsonNode list = root.path("paragraphs");
        if (!root.isObject() || root.size() != 1 || !list.isArray() || list.isEmpty()
                || list.size() > MOST_PARAGRAPHS) {
            throw new ReplyRejectedException("it does not have the asked shape");
        }
        List<String> paragraphs = new ArrayList<>();
        for (JsonNode paragraph : list) {
            if (!paragraph.isString() || paragraph.asString().isBlank()) {
                throw new ReplyRejectedException("it does not have the asked shape");
            }
            paragraphs.add(paragraph.asString().strip());
        }
        return paragraphs;
    }

    private static void requireSentNumbers(String paragraph, FactsText sent) {
        if (!SENTENCE_END.matcher(paragraph).find()) {
            throw new ReplyRejectedException("a paragraph does not end as a sentence");
        }
        String text = withoutNameAndDates(paragraph, sent);
        requireReadable(text);
        Set<Given> given = new java.util.HashSet<>();
        read(withoutNameAndDates(sent.text(), sent), found -> given.add(found.given()));
        Set<String> years = sent.periodEnds().stream()
                .map(end -> Integer.toString(end.getYear()))
                .collect(Collectors.toSet());
        StringBuilder rest = new StringBuilder(text);
        read(text, found -> {
            if (!wasSent(found, given, years)) {
                throw new ReplyRejectedException("it has a number that was not sent as written");
            }
            requireAllowedAround(text, found);
            for (int index = found.start(); index < found.end(); index++) {
                rest.setCharAt(index, ' ');
            }
        });
        if (UNIT_WORD.matcher(rest).find()) {
            throw new ReplyRejectedException("it has a unit without a number");
        }
    }

    private static void requireReadable(String text) {
        if (!READABLE.matcher(text).matches() || SPLIT_DIGITS.matcher(text).find()
                || STRAY_DASH.matcher(text).find() || SIGN_IN_WORDS.matcher(text).find()) {
            throw new ReplyRejectedException("it has something that cannot be checked");
        }
        String words = ORDINARY_ONE.matcher(text).replaceAll("");
        if (NUMBER_WORD.matcher(words).find() || SCALE.matcher(words).find()) {
            throw new ReplyRejectedException("it has a number or a scale in words");
        }
    }

    private static void requireAllowedAround(String text, Found found) {
        String before = OWN_PREFIX.matcher(found.before()).replaceFirst("");
        if (!MAY_PRECEDE.matcher(before).find()
                || !MAY_FOLLOW.matcher(text.substring(found.end())).find()) {
            throw new ReplyRejectedException("it has words around a number that are not allowed");
        }
    }

    private static boolean wasSent(Found found, Set<Given> given, Set<String> years) {
        Given number = found.given();
        boolean bare = number.unit() == Unit.PLAIN && !number.negative();
        if (bare && years.contains(number.value().toPlainString())
                && YEAR_BEFORE.matcher(found.before()).find()) {
            return true;
        }
        // "a loss of" or "losses of" says the sign in words, so only a negative figure may follow it
        if (LOSS_BEFORE.matcher(found.before()).find()) {
            return given.contains(number.asNegative());
        }
        return given.contains(number);
    }

    /** Every number of the text; one that cannot be read rejects the reply. */
    private static void read(String text, Consumer<Found> each) {
        Matcher digits = DIGITS.matcher(text);
        while (digits.find()) {
            String before = text.substring(0, digits.start());
            String after = text.substring(digits.end());
            if (!WELL_FORMED.matcher(digits.group()).matches()
                    || !before.isEmpty() && Character.isLetter(before.charAt(before.length() - 1))) {
                throw new ReplyRejectedException("it has a number that cannot be read");
            }
            Unit unit = Unit.PLAIN;
            int length = 0;
            for (Unit candidate : Unit.values()) {
                Matcher match = candidate.after.matcher(after);
                if (candidate != Unit.PLAIN && match.find()) {
                    unit = candidate;
                    length = match.end();
                    break;
                }
            }
            if (length == 0 && !after.isEmpty() && Character.isLetter(after.charAt(0))) {
                throw new ReplyRejectedException("it has a number that cannot be read");
            }
            if (CURRENCY_BEFORE.matcher(before).find()) {
                if (unit == Unit.PERCENT || unit == Unit.TIMES) {
                    throw new ReplyRejectedException("it has a number that cannot be read");
                }
                unit = unit == Unit.PLAIN ? Unit.RUPEES : unit;
            }
            BigDecimal value =
                    new BigDecimal(digits.group().replace(",", "")).stripTrailingZeros();
            Given number = new Given(value, SIGN_BEFORE.matcher(before).find(), unit);
            each.accept(new Found(number, before, digits.start(), digits.end() + length));
        }
    }

    /** A date is allowed whole, so that its day and month never pass as figures. */
    private static String withoutNameAndDates(String text, FactsText sent) {
        String left = text.replaceAll("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(sent.companyName())
                + "(?![\\p{L}\\p{N}])", "company");
        for (LocalDate end : sent.periodEnds()) {
            for (String form : List.of("d MMMM yyyy", "MMMM d, yyyy", "MMMM yyyy")) {
                left = left.replaceAll("(?<!\\d)" + Pattern.quote(
                        DateTimeFormatter.ofPattern(form, Locale.ENGLISH).format(end)) + "(?!\\d)",
                        "date");
            }
        }
        return left;
    }
}
