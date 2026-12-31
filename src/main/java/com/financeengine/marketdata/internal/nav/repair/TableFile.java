package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.profile.NavDateFormat;
import com.financeengine.marketdata.internal.nav.profile.Separator;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A file that looks like a delimited table: a header of at least eight columns, and most of the
 * divided lines below it divided the same way.
 *
 * @param rows the lines with as many fields as the header
 */
record TableFile(String header, Separator separator, List<String> rows) {

    private static final int MIN_ROWS = 3;
    private static final int MAX_HEADER = 500;
    // As the parser knows a heading, which names the category of the rows below it.
    private static final Pattern HEADING =
            Pattern.compile("\\s*(Open\\s+Ended|Close\\s+Ended|Interval\\s+Fund)\\s+Schemes.*");

    private static final Pattern NUMBERED_DATE = Pattern.compile("([0-9]{2})[-/.]([0-9]{2})[-/.][0-9]{4}");
    // As the parser knows a price and a scheme code.
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,20}(\\.[0-9]{0,20})?|\\.[0-9]{1,20}");
    private static final Pattern CODE = Pattern.compile("[0-9]{1,9}");

    static Optional<TableFile> read(Reader text) throws IOException {
        BufferedReader lines = new BufferedReader(text);
        String first = lines.readLine();
        if (first == null) {
            return Optional.empty();
        }
        String header = first.startsWith("\uFEFF") ? first.substring(1) : first;
        if (header.isEmpty() || header.length() > MAX_HEADER || header.indexOf('\0') >= 0) {
            return Optional.empty();
        }
        Separator separator = Arrays.stream(Separator.values())
                .max(Comparator.comparingInt(candidate -> candidate.split(header).length))
                .orElseThrow();
        int columns = separator.split(header).length;
        if (columns < Field.values().length) {
            return Optional.empty();
        }
        List<String> rows = new ArrayList<>();
        int others = 0;
        for (String line = lines.readLine(); line != null; line = lines.readLine()) {
            int fields = separator.split(line).length;
            if (fields == columns) {
                rows.add(line);
            } else if (fields > 1 && !HEADING.matcher(line).matches()) {
                others++;
            }
        }
        return rows.size() >= MIN_ROWS && rows.size() > others
                ? Optional.of(new TableFile(header, separator, rows))
                : Optional.empty();
    }

    List<String> columns() {
        return Arrays.asList(separator.split(header));
    }

    /**
     * The format that reads the most dates of a column. Empty if none reads any, or if it is a day-first
     * one in numbers and a date of the column can only be read month first.
     */
    Optional<NavDateFormat> dateFormat(int column) {
        List<String> dates = rows.stream().map(row -> separator.split(row)[column - 1].strip()).toList();
        NavDateFormat best = null;
        long most = 0;
        for (NavDateFormat format : NavDateFormat.values()) {
            long read = dates.stream().filter(date -> format.parse(date).isPresent()).count();
            if (read > most) {
                best = format;
                most = read;
            }
        }
        boolean dayFirstNumbers = best != null && best.name().startsWith("DD_MM_");
        return dayFirstNumbers && dates.stream().anyMatch(TableFile::isMonthFirstOnly)
                ? Optional.empty()
                : Optional.ofNullable(best);
    }

    private static boolean isMonthFirstOnly(String date) {
        Matcher parts = NUMBERED_DATE.matcher(date);
        return parts.matches() && Integer.parseInt(parts.group(1)) <= 12 && Integer.parseInt(parts.group(2)) > 12;
    }

    /**
     * The numbers of a column, by the fund and date of their row; empty unless more than half of the rows
     * hold a number above zero there.
     */
    Optional<Map<StoredNavs.Key, BigDecimal>> numbers(int column, int codeColumn, int dateColumn,
            NavDateFormat format) {
        Map<StoredNavs.Key, BigDecimal> numbers = new HashMap<>();
        int positive = 0;
        for (String row : rows) {
            String[] fields = separator.split(row);
            String text = fields[column - 1].strip();
            if (!NUMBER.matcher(text).matches() || new BigDecimal(text).signum() == 0) {
                continue;
            }
            positive++;
            String code = fields[codeColumn - 1].strip();
            Optional<LocalDate> date = format.parse(fields[dateColumn - 1].strip());
            if (CODE.matcher(code).matches() && date.isPresent()) {
                numbers.put(new StoredNavs.Key(Integer.parseInt(code), date.get()), new BigDecimal(text));
            }
        }
        return positive * 2 > rows.size() ? Optional.of(numbers) : Optional.empty();
    }
}
