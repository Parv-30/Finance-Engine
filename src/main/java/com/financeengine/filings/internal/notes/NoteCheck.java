package com.financeengine.filings.internal.notes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a reply must be to be kept: the asked shape, plain text, each quote a whole sentence or
 * clause of its page, and
 * no number in the model's own words that its quote does not have with the same sign, money mark
 * and unit. A note that is not so is dropped and counted; a reply of another shape, or with no note
 * left of those it had, is rejected.
 */
final class NoteCheck {

    static final int MOST_NOTES = 10;
    // fewer can be cut to say anything
    static final int FEWEST_QUOTE_WORDS = 5;
    private static final int LONGEST_TOPIC = 80;
    private static final int LONGEST_QUOTE = 600;
    private static final int LONGEST_SUMMARY = 500;
    private static final int MOST_SENTENCES = 2;

    private static final Set<String> FIELDS = Set.of("topic", "quote", "page", "summary");
    // links, markup, control and invisible characters
    private static final Pattern NOT_PLAIN =
            Pattern.compile("(?i)://|www\\.|[<>`#*\\[\\]{}|]|\\p{Cc}|\\p{Cf}");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern OTHER_NUMERAL = Pattern.compile("[\\p{N}&&[^0-9]]");
    private static final Pattern NUMBER = Pattern.compile("(?i)"
            // a sign or a money mark that belongs to the number
            + "(?<prefix>(?:(?<![\\p{L}\\p{N}])[-−–(] ?)?(?:(?:₹|\\$|€|£|\\brs\\.?|\\binr) ?)?(?:[-−–] ?)?)"
            + "(?<digits>\\d+(?:[.,]\\d+)*)"
            + "(?<unit> ?%| ?(?:per ?cent|percentage points?|basis points?|bps"
            + "|(?:lakhs?|lacs?|thousands?)[ -]crores?|trillions?|tn|crores?|cr|lakhs?|lacs?"
            + "|millions?|mn|billions?|bn|thousands?|times|rupees?)\\b|[a-z]+)?"
            + "(?<close> ?\\))?");
    // a scale of two words comes first, so that it is taken as one
    private static final Pattern NUMBER_WORD = Pattern.compile("(?i)\\b((?:lakh|lac|thousand)s?[ -]crore"
            + "|zero|nil|one|couple|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|\\w+teen"
            + "|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|lakh|lac|crore"
            + "|million|billion|trillion|tn|dozen|half|halv\\w*|third|quarter|\\w+fold|doubl\\w*"
            + "|tripl\\w*|trebl\\w*|quadrupl\\w*|quintupl\\w*|twice|thrice|percent|per cent)s?\\b");
    private static final Pattern ABBREVIATION =
            Pattern.compile("(?i)\\b(rs|ltd|no|co|inc|mr|dr|e\\.g|i\\.e|approx|viz)\\.");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?]+(?=\\s|$)");

    // Where a quote may start and end: the marks that close a sentence or a clause, and bullets.
    private static final String BOUNDARIES = ".!?;:,•";
    private static final Pattern CLOSERS = Pattern.compile("[\"”’')\\]]+$");
    // a full stop after one of these, or after a single letter, ends nothing
    static final Pattern ENDS_ABBREVIATED = Pattern.compile(
            "(?i)\\b(rs|ltd|pvt|no|nos|co|inc|mr|mrs|ms|dr|st|vs|e\\.g|i\\.e|approx|viz|\\p{L})\\.$");
    private static final Pattern BOUNDARY_AHEAD = Pattern.compile("^[.!?;:,][\"”’')\\]]*( |$)");
    private static final Pattern MONEY_OR_SIGN_BEHIND =
            Pattern.compile("(?i)(₹|\\$|€|£|\\brs\\.?|\\binr|[-−–(])\\)?\\s*[:,]?\\s*$");
    private static final Pattern WANTS_A_UNIT =
            Pattern.compile("(?i)(\\d|\\blakhs?|\\blacs?|\\bthousands?)[\\])]?[,;:]?$");
    private static final Pattern UNIT_AHEAD = Pattern.compile("(?i)^\\s*[,;:]?\\s*(%|(per ?cent|percentage"
            + "|crores?|cr|lakhs?|lacs?|millions?|mn|billions?|bn|trillions?|tn|thousands?|times|rupees?)\\b)");

    record Checked(String topic, String quote, int page, String summary) {
    }

    /**
     * A page as it was sent, with what the check knows of its layout. Nothing here is added to the
     * text that is quoted and stored.
     *
     * @param headingEnds where a heading ends, as lengths of the text with each run of white space
     *     as one space: a quote may start after one of them
     * @param shown the text as arranged by position, which a quote must be part of too; null where
     *     columns stand side by side and this order mixes them
     */
    record Page(String text, Set<Integer> headingEnds, String shown) {

        static Page of(String text) {
            return new Page(text, Set.of(), null);
        }
    }

    record Result(List<Checked> notes, int dropped) {
    }

    private NoteCheck() {
    }

    /** @param pages each page that was sent */
    static Result notes(String reply, Map<Integer, Page> pages) {
        JsonNode root;
        try {
            root = JsonMapper.shared().readTree(reply);
        } catch (JacksonException e) {
            throw new NoteRejectedException("it is not JSON");
        }
        JsonNode list = root.path("notes");
        require(root.isObject() && root.size() == 1 && list.isArray() && list.size() <= MOST_NOTES,
                "it does not have the asked shape");
        List<Checked> notes = new ArrayList<>();
        List<NoteRejectedException> failed = new ArrayList<>();
        list.forEach(node -> {
            try {
                notes.add(note(node, pages));
            } catch (NoteRejectedException e) {
                failed.add(e);
            }
        });
        if (notes.isEmpty() && !failed.isEmpty()) {
            throw failed.getFirst();
        }
        return new Result(notes, failed.size());
    }

    private static Checked note(JsonNode node, Map<Integer, Page> pages) {
        require(node.isObject() && Set.copyOf(node.propertyNames()).equals(FIELDS)
                && node.path("page").isInt(), "it does not have the asked shape");
        int page = node.path("page").asInt();
        require(pages.containsKey(page), "it cites a page that was not sent");
        String quote = squashed(text(node, "quote", LONGEST_QUOTE));
        require(words(quote.split(" ")) >= FEWEST_QUOTE_WORDS, "a quote is too short");
        Page sent = pages.get(page);
        require(stands(quote, squashed(sent.text()), sent.headingEnds()),
                "a quote is not a whole sentence or clause of its page");
        require(sent.shown() == null || squashed(sent.shown()).contains(quote),
                "a quote does not read so on the page");
        String topic = text(node, "topic", LONGEST_TOPIC);
        String summary = text(node, "summary", LONGEST_SUMMARY);
        requireAddsNothing(topic, quote);
        requireAddsNothing(summary, quote);
        require(sentences(summary) <= MOST_SENTENCES, "a summary is too long");
        return new Checked(topic, quote, page, summary);
    }

    private static String text(JsonNode node, String field, int longest) {
        JsonNode value = node.path(field);
        // squashed, as a non-breaking space is not blank to isBlank
        require(value.isString() && !squashed(value.asString()).isEmpty()
                && value.asString().length() <= longest,
                "a text is missing or too long");
        return value.asString().strip();
    }

    static String squashed(String text) {
        return SPACES.matcher(text).replaceAll(" ").strip();
    }

    private static long words(String[] tokens) {
        return Stream.of(tokens).filter(token -> token.codePoints().anyMatch(Character::isLetterOrDigit))
                .count();
    }

    /** Whether the quote is on the page as a whole sentence or clause. */
    private static boolean stands(String quote, String page, Set<Integer> headingEnds) {
        for (int at = page.indexOf(quote); at >= 0; at = page.indexOf(quote, at + 1)) {
            String behind = page.substring(0, at);
            String ahead = page.substring(at + quote.length());
            if ((startsWhole(quote, behind) || headingEnds.contains(behind.stripTrailing().length()))
                    && endsWhole(quote, ahead)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWhole(String quote, String behind) {
        if (behind.isEmpty()) {
            return true;
        }
        if (Character.isDigit(quote.charAt(0)) && MONEY_OR_SIGN_BEHIND.matcher(behind).find()) {
            return false;
        }
        if (behind.stripTrailing().endsWith("•")) {
            return true;
        }
        return behind.endsWith(" ") && endsAClause(behind.stripTrailing());
    }

    private static boolean endsWhole(String quote, String ahead) {
        if (ahead.isEmpty()) {
            return true;
        }
        if (WANTS_A_UNIT.matcher(quote).find() && UNIT_AHEAD.matcher(ahead).find()) {
            return false;
        }
        if (ahead.startsWith(" ") && endsAClause(quote)) {
            return true;
        }
        return BOUNDARY_AHEAD.matcher(ahead).find()
                && !(ahead.startsWith(".") && ENDS_ABBREVIATED.matcher(quote + ".").find());
    }

    private static boolean endsAClause(String text) {
        String bare = CLOSERS.matcher(text).replaceFirst("");
        return !bare.isEmpty() && BOUNDARIES.indexOf(bare.charAt(bare.length() - 1)) >= 0
                && !ENDS_ABBREVIATED.matcher(bare).find();
    }

    private static void requireAddsNothing(String own, String quote) {
        require(!NOT_PLAIN.matcher(own).find(), "it has a link, markup or hidden characters");
        require(OTHER_NUMERAL.matcher(own).results()
                .allMatch(numeral -> quote.contains(numeral.group())), "it has a number not in the quote");
        require(numbers(quote).containsAll(numbers(own)), "it has a number not in the quote");
        require(words(quote).containsAll(words(own)), "it has a number in words not in the quote");
    }

    /** Each number with what gives it its meaning, written one way. */
    private static Set<String> numbers(String text) {
        Set<String> found = new HashSet<>();
        Matcher number = NUMBER.matcher(text);
        while (number.find()) {
            String prefix = number.group("prefix").toLowerCase(Locale.ROOT).replace(" ", "")
                    .replace("−", "-").replace("–", "-").replaceAll("rs\\.?|inr", "₹");
            boolean bracketed = prefix.startsWith("(") && number.group("close") != null;
            prefix = bracketed ? "-" + prefix.substring(1) : prefix.replace("(", "");
            found.add(prefix + number.group("digits").replace(",", "") + unit(number.group("unit")));
        }
        return found;
    }

    private static String unit(String printed) {
        if (printed == null) {
            return "";
        }
        String unit = printed.strip().toLowerCase(Locale.ROOT);
        if (unit.equals("percent") || unit.equals("per cent")) {
            return "%";
        }
        if (unit.equals("cr")) {
            return "crore";
        }
        unit = unit.replaceFirst("^(lakh|lac|thousand)s?[ -]crores?$", "$1 crore");
        return unit.replaceFirst("^(crore|lakh|lac|million|billion|trillion|thousand|rupee|point)s$", "$1");
    }

    private static Set<String> words(String text) {
        Set<String> found = new HashSet<>();
        NUMBER_WORD.matcher(text).results()
                .forEach(word -> found.add(word.group(1).toLowerCase(Locale.ROOT).replaceFirst("s?[ -]crore$", " crore")));
        return found;
    }

    private static long sentences(String summary) {
        String text = ABBREVIATION.matcher(summary).replaceAll("$1");
        return SENTENCE_END.splitAsStream(text).filter(part -> !part.isBlank()).count();
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new NoteRejectedException(reason);
        }
    }
}
