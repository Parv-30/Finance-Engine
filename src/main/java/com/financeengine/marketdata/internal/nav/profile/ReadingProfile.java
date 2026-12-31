package com.financeengine.marketdata.internal.nav.profile;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * How to read the files that have one header line.
 *
 * @param layout the built-in layout such a file is rewritten into
 * @param headerLine the file's first line, without a byte order mark
 */
public record ReadingProfile(NavLayout layout, String headerLine, Separator separator, NavDateFormat dateFormat,
        Columns columns) {

    static final int MAX_HEADER = 500;

    /** The column of each field, counted from 1. */
    public record Columns(int schemeCode, int isinGrowth, int isinReinvestment, int name, int plan, int option,
            int nav, int date) {

        private List<Integer> all() {
            return List.of(schemeCode, isinGrowth, isinReinvestment, name, plan, option, nav, date);
        }
    }

    public ReadingProfile {
        if (!isStorable(headerLine)) {
            throw new IllegalArgumentException("The header line is not one line of 1 to " + MAX_HEADER
                    + " characters");
        }
        int count = separator.split(headerLine).length;
        List<Integer> all = columns.all();
        if (all.stream().anyMatch(column -> column < 1 || column > count)
                || all.stream().distinct().count() != all.size()) {
            throw new IllegalArgumentException("Each field needs its own column from 1 to " + count);
        }
        // Old files have this header too, so only their dates may be read differently.
        if (headerLine.equals(BuiltInLayout.of(layout).header())
                && (separator != Separator.SEMICOLON || dateFormat == NavDateFormat.DD_MMM_YYYY
                        || !columns.equals(BuiltInLayout.of(layout).columns()))) {
            throw new IllegalArgumentException("Under the built-in header only the date format may differ");
        }
    }

    static boolean isStorable(String headerLine) {
        return !headerLine.isEmpty() && headerLine.length() <= MAX_HEADER
                && headerLine.chars().noneMatch(c -> c == '\0' || c == '\r' || c == '\n');
    }

    /**
     * Whether a file with this header is one to convert. Under a new header every file is. Under the
     * built-in header only a file with the new dates is: more of its rows have a date of the new format
     * than of the built-in one, so that an old file with a damaged row is read as before.
     *
     * @param rows the lines after the header
     */
    public boolean appliesTo(BufferedReader rows) throws IOException {
        if (!headerLine.equals(BuiltInLayout.of(layout).header())) {
            return true;
        }
        int newDates = 0;
        int oldDates = 0;
        for (String line = rows.readLine(); line != null; line = rows.readLine()) {
            Optional<String> date = dateOf(separator.split(line));
            if (date.flatMap(NavDateFormat.DD_MMM_YYYY::parse).isPresent()) {
                oldDates++;
            } else if (date.flatMap(dateFormat::parse).isPresent()) {
                newDates++;
            }
        }
        return newDates > oldDates;
    }

    /**
     * The date of a line split into its fields. A date in the header's last column is the line's last
     * field, however many fields the line has, as the parser takes it.
     */
    Optional<String> dateOf(String[] fields) {
        boolean last = columns.date() == separator.split(headerLine).length;
        return field(fields, last ? fields.length : columns.date());
    }

    Optional<String> schemeCodeOf(String[] fields) {
        return field(fields, columns.schemeCode());
    }

    private static Optional<String> field(String[] fields, int column) {
        return column <= fields.length ? Optional.of(fields[column - 1].strip()) : Optional.empty();
    }

    /**
     * The file in the built-in layout, line for line, so that line numbers still point into the file.
     * Reading it fails with a {@code PermanentStepException} if the file has another header.
     */
    public Reader convert(Reader file) {
        return new ConvertingReader(this, file);
    }

    /** A date that is not of the profile's format is left for the parser to judge. */
    String builtInDate(String text) {
        if (dateFormat == NavDateFormat.DD_MMM_YYYY) {
            return text;
        }
        Optional<LocalDate> date = dateFormat.parse(text.strip());
        return date.map(NavDateFormat.DD_MMM_YYYY::format).orElse(text);
    }
}
