package com.financeengine.filings.internal.extract;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dates as column headings print them. */
final class Dates {

    private static final String MONTH = "(?<m%s>jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?";
    private static final String DAY = "(?<d%s>\\d{1,2})(st|nd|rd|th)?";
    private static final Pattern DATE = Pattern.compile("(?i)\\b(?:"
            + DAY.formatted("1") + "[ -]" + MONTH.formatted("1") + "[ ,-]+(?<y1>\\d{4}|\\d{2})"
            + "|" + MONTH.formatted("2") + " " + DAY.formatted("2") + " ?,? ?(?<y2>\\d{4})"
            + "|(?<d3>\\d{2})[./-](?<m3>\\d{2})[./-](?<y3>\\d{4}|\\d{2}))\\b");
    /** A financial year such as 2024-25, which ends on 31 March of the second year. */
    private static final Pattern FINANCIAL_YEAR =
            Pattern.compile("(?<![\\w./-])((?:19|20)\\d\\d)[-\u2013](\\d\\d)(?![\\w./-])");
    private static final Pattern DAY_AND_MONTH = Pattern.compile("(?i)\\b(?:"
            + DAY.formatted("1") + " " + MONTH.formatted("1")
            + "|" + MONTH.formatted("2") + " " + DAY.formatted("2") + ")(?![a-z0-9])");
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d\\d\\b");
    private static final List<String> MONTHS = List.of(
            "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");

    /** Where a date stands in a text. */
    record Found(int start, int end, LocalDate date, boolean financialYear) {
    }

    private Dates() {
    }

    static List<Found> find(String text) {
        List<Found> found = new ArrayList<>();
        Matcher matcher = DATE.matcher(text);
        while (matcher.find()) {
            String form = matcher.group("d1") != null ? "1" : matcher.group("d2") != null ? "2" : "3";
            add(found, matcher, matcher.group("y" + form), matcher.group("m" + form), matcher.group("d" + form));
        }
        financialYears(text, found);
        found.sort(Comparator.comparingInt(Found::start));
        return found;
    }

    private static void financialYears(String text, List<Found> found) {
        Matcher matcher = FINANCIAL_YEAR.matcher(text);
        while (matcher.find()) {
            int end = Integer.parseInt(matcher.group(1)) + 1;
            if (end % 100 == Integer.parseInt(matcher.group(2))) {
                found.add(new Found(matcher.start(), matcher.end(), LocalDate.of(end, 3, 31), true));
            }
        }
    }

    /** A day and month with no year, where a heading is wrapped. */
    static List<Found> daysAndMonths(String text, int year) {
        List<Found> found = new ArrayList<>();
        Matcher matcher = DAY_AND_MONTH.matcher(text);
        while (matcher.find()) {
            String form = matcher.group("d1") != null ? "1" : "2";
            add(found, matcher, String.valueOf(year), matcher.group("m" + form), matcher.group("d" + form));
        }
        return found;
    }

    static List<Integer> years(String text) {
        return YEAR.matcher(text).results().map(match -> Integer.parseInt(match.group())).toList();
    }

    private static void add(List<Found> found, Matcher matcher, String year, String month, String day) {
        int number = Character.isDigit(month.charAt(0))
                ? Integer.parseInt(month)
                : MONTHS.indexOf(month.toLowerCase(java.util.Locale.ROOT)) + 1;
        int fullYear = Integer.parseInt(year) + (year.length() == 2 ? 2000 : 0);
        try {
            found.add(new Found(matcher.start(), matcher.end(),
                    LocalDate.of(fullYear, number, Integer.parseInt(day)), false));
        } catch (DateTimeException notADate) {
            // Figures can look like a date; they are then no heading.
        }
    }
}
