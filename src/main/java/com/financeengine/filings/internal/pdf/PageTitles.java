package com.financeengine.filings.internal.pdf;

import com.financeengine.filings.internal.statement.Basis;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What stands over a page's column headings, and so whose statement it prints. A report also prints
 * statements of subsidiaries in the same words, and their titles take endless forms. So nothing is
 * looked for that would give another company away: every line must be one that is recognised.
 */
public final class PageTitles {

    private static final String MONTH =
            "(january|february|march|april|may|june|july|august|september|october|november|december"
            + "|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)\\b\\.?";
    private static final String DAY = "\\d{1,2}(st|nd|rd|th)?";
    private static final String DATE = "(" + DAY + "[ -]" + MONTH + "([ ,-]+(\\d{4}|\\d{2}))?"
            + "|" + MONTH + " " + DAY + "( ?,? ?\\d{4})?"
            + "|\\d{2}[./-]\\d{2}[./-](\\d{4}|\\d{2})"
            + "|(fy ?)?(19|20)\\d\\d([-\u2013]\\d\\d)?)";
    static final String PERIOD = "((as at|as on|for the( financial)? (year|period)( (ended|ending))?( on)?) )?"
            + DATE;
    /** A letter for the rupee sign is what some fonts give. */
    static final String UNIT_CAPTION = "\\(?(all )?(amounts? )?(are )?((in|\u20b9|`|rs\\.?|inr|rupees|[chik](?= in)) ?)+"
            + "((crores?|lakhs?|lacs?|millions?|billions?|thousands?|hundreds?|cr\\.?|mn\\.?|'000|000s)"
            + "( (of )?)?)+(,? (except|unless) [^()]{0,60})?\\)?";
    static final String CONTINUED = "[(\\-\u2013\u2014]? ?(contd|cont'd|continued)\\.? ?\\)?";

    private static final Pattern RUNNING_HEAD =
            Pattern.compile("(standalone|consolidated) financial statements( ?" + CONTINUED + ")?");
    private static final Pattern PERIOD_OR_UNIT = Pattern.compile(
            // A spread prints the caption over each of its columns, on one line.
            PERIOD + "|" + UNIT_CAPTION + "( " + UNIT_CAPTION + ")*");
    private static final Pattern DATES = Pattern.compile("\\b" + DATE);
    private static final Pattern UNITS = Pattern.compile(UNIT_CAPTION.replace("\\(?(all", "\\((all"));
    private static final Pattern NAMES_A_COLUMN = Pattern.compile("\\b(particulars|notes?|as at as at)\\b");
    private static final Pattern COLUMN_WORDS = Pattern.compile(
            "\\b(particulars|notes?|no|ref|as|at|on|for|the|year|ended)\\b");
    private static final Pattern MONTH_NAME = Pattern.compile(
            "\\b(january|february|march|april|may|june|july|august|september|october|november|december)\\b");
    private static final Pattern FIGURES_AT_END =
            Pattern.compile(".*\\s\\(?\\d[\\d,.]*\\)?\\s+\\(?\\d[\\d,.]*\\)?");
    private static final Pattern PAGE_NUMBERS = Pattern.compile("^\\d+ | \\d+$");
    private static final int FOOTER_LINES = 3;

    private final PageRules rules;
    private final String company;

    public PageTitles(PageRules rules, String company) {
        this.rules = rules;
        this.company = withoutShortForms(plain(company));
    }

    static String plain(String line) {
        return line.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /**
     * Whether the page is shown to be the company's: down to its column headings it has a statement
     * heading and nothing unknown, and either a title naming the company or the report's running
     * head together with a footer naming it.
     */
    public boolean isCompanys(List<String> lines, StatementPart part) {
        boolean named = false;
        boolean runningHead = false;
        boolean heading = false;
        for (String line : lines.stream().map(PageTitles::plain).toList()) {
            if (isColumnHeading(line)) {
                return !company.isEmpty() && heading && (named || runningHead && isNamedByFooter(lines));
            }
            if (!isRecognised(line, part)) {
                return false;
            }
            named |= isCompanyName(line);
            runningHead |= RUNNING_HEAD.matcher(line).matches();
            heading |= rules.isHeading(line, part);
        }
        return false;
    }

    /**
     * A page with no title of its own, opening straight on the column headings.
     *
     * @param before the basis of the page it would carry on
     */
    public boolean isContinuation(List<String> lines, Set<Basis> before) {
        for (String line : lines.stream().map(PageTitles::plain).toList()) {
            if (isColumnHeading(line)) {
                return true;
            }
            boolean runningHead = RUNNING_HEAD.matcher(line).matches() && !before.isEmpty()
                    && before.equals(named(line));
            if (!runningHead && !PERIOD_OR_UNIT.matcher(line).matches() && !isCompanyName(line)) {
                return false;
            }
        }
        return false;
    }

    /** The heading's own word decides; without one, the words at the top of the page. */
    public Set<Basis> basis(List<String> lines, StatementPart part) {
        List<String> top = lines.stream().limit(rules.headingLines()).map(PageTitles::plain).toList();
        return titleLines(lines).stream()
                .filter(line -> rules.isHeading(line, part))
                .findFirst()
                .map(this::named)
                .filter(own -> !own.isEmpty())
                .orElseGet(() -> named(String.join(" ", top)));
    }

    /** A line over the figures is not recognised, so the page may be another company's. */
    boolean isTitledOtherwise(List<String> lines, StatementPart part) {
        // All of them: a name can stand below the lines searched for the heading.
        return aboveFigures(lines.stream())
                .takeWhile(line -> !isColumnHeading(line))
                .anyMatch(line -> !isRecognised(line, part));
    }

    /** The lines at the top that stand before the first line of figures. */
    List<String> titleLines(List<String> lines) {
        return aboveFigures(lines.stream().limit(rules.headingLines())).toList();
    }

    private static Stream<String> aboveFigures(Stream<String> lines) {
        return lines.map(PageTitles::plain)
                .takeWhile(line -> !FIGURES_AT_END.matcher(line).matches() || MONTH_NAME.matcher(line).find());
    }

    private boolean isRecognised(String line, StatementPart part) {
        return isCompanyName(line) || RUNNING_HEAD.matcher(line).matches() || rules.isHeading(line, part)
                || PERIOD_OR_UNIT.matcher(line).matches();
    }

    private boolean isCompanyName(String line) {
        return withoutShortForms(line).equals(company);
    }

    /** Only dates and the words that head columns: a sentence with two years is none. */
    private static boolean isColumnHeading(String line) {
        // On its own it is also the title of a page of notes.
        if (line.equals("notes") || line.equals("note")) {
            return false;
        }
        String withoutUnit = UNITS.matcher(line).replaceAll(" ");
        boolean named = NAMES_A_COLUMN.matcher(withoutUnit).find()
                || DATES.matcher(withoutUnit).results().count() >= 2;
        String rest = COLUMN_WORDS.matcher(DATES.matcher(withoutUnit).replaceAll(" ")).replaceAll(" ");
        return named && rest.matches("[\\W_]*");
    }

    private Set<Basis> named(String text) {
        Set<Basis> found = EnumSet.noneOf(Basis.class);
        for (Basis basis : Basis.values()) {
            if (text.matches(".*\\b" + basis.name().toLowerCase(Locale.ROOT) + "\\b.*")) {
                found.add(basis);
            }
        }
        return found;
    }

    private boolean isNamedByFooter(List<String> lines) {
        return lines.stream()
                .skip(Math.max(0, lines.size() - FOOTER_LINES))
                .map(line -> withoutShortForms(plain(line)))
                .anyMatch(line -> PAGE_NUMBERS.matcher(line).find()
                        && PAGE_NUMBERS.matcher(line).replaceAll("").equals(company));
    }

    private static String withoutShortForms(String name) {
        return name.replaceAll("\\bltd\\b\\.?", "limited").replaceAll("[.,]+$", "");
    }
}
