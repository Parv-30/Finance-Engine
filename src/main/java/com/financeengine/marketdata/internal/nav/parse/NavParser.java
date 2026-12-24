package com.financeengine.marketdata.internal.nav.parse;

import com.financeengine.engine.api.PermanentStepException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads a NAV file. The text is untrusted, so each value must match its shape exactly. Lines may
 * end in CRLF or LF. A data row is a line with semicolons. A heading line names the scheme type and
 * category of the rows below it.
 */
public final class NavParser {

    private static final Pattern SCHEME_CODE = Pattern.compile("[0-9]{1,9}");
    // No sign or exponent, and short enough that a damaged file cannot produce an enormous number.
    // The publisher also writes "16." and ".1701".
    private static final Pattern NAV = Pattern.compile("[0-9]{1,20}(\\.[0-9]{0,20})?|\\.[0-9]{1,20}");
    private static final Pattern DATE_SHAPE = Pattern.compile("[0-9]{2}-[A-Za-z]{3}-[0-9]{4}");
    private static final Pattern HEADING = Pattern.compile("\\s*(Open\\s+Ended|Close\\s+Ended|Interval\\s+Fund)\\s+Schemes.*");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    // The first bracket only, as a type may hold brackets of its own.
    private static final Pattern BEFORE_FIRST_BRACKET = Pattern.compile("^([^(]*?) \\(");
    private static final int MAX_HEADING = 200;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);

    private NavParser() {
    }

    /**
     * @param text read to the end and left open
     * @throws PermanentStepException if the first line is not the layout's header line
     */
    public static ParsedNavFile parse(NavLayout layout, Reader text) throws IOException {
        BufferedReader lines = new BufferedReader(text);
        requireHeader(layout, lines.readLine());
        List<NavRow> rows = new ArrayList<>();
        List<HeldLine> unreadable = new ArrayList<>();
        int lineNumber = 1;
        String category = null;
        for (String line = lines.readLine(); line != null; line = lines.readLine()) {
            lineNumber++;
            if (line.indexOf(';') >= 0) {
                // The database cannot keep a NUL character.
                read(layout, lineNumber, clean(line), category, rows, unreadable);
            } else if (HEADING.matcher(line).matches()) {
                category = heading(clean(line));
            }
        }
        return new ParsedNavFile(layout, rows, unreadable);
    }

    /** One data line read on its own, as a row held for review is; empty if it is not readable. */
    public static Optional<NavRow> row(NavLayout layout, int lineNumber, String line) {
        List<NavRow> rows = new ArrayList<>(1);
        read(layout, lineNumber, line, null, rows, new ArrayList<>(1));
        return rows.stream().findFirst();
    }

    // The database cannot keep a NUL character.
    private static String clean(String line) {
        return line.replace('\0', '\uFFFD');
    }

    // The two layouts space a heading differently, so the spacing is made one.
    private static String heading(String line) {
        String text = SPACES.matcher(line).replaceAll(" ").strip()
                .replace("( ", "(")
                .replace(" )", ")");
        text = BEFORE_FIRST_BRACKET.matcher(text).replaceFirst("$1(");
        return text.length() <= MAX_HEADING ? text : text.substring(0, MAX_HEADING);
    }

    private static void requireHeader(NavLayout layout, String line) {
        // A byte order mark says how the file is encoded and is no part of the header.
        String header = line != null && line.startsWith("\uFEFF") ? line.substring(1) : line;
        if (!layout.header.equals(header)) {
            throw new PermanentStepException("The " + layout + " NAV file does not start with its header line");
        }
    }

    private static void read(NavLayout layout, int lineNumber, String line, String category,
            List<NavRow> rows, List<HeldLine> unreadable) {
        String[] fields = line.split(";", -1);
        if (fields.length != NavLayout.FIELD_COUNT) {
            unreadable.add(held(lineNumber, line, HoldReason.WRONG_FIELD_COUNT, fields));
            return;
        }
        for (int i = 0; i < fields.length; i++) {
            fields[i] = fields[i].strip();
        }
        LocalDate date = date(fields[NavLayout.DATE]);
        HoldReason fault = fault(fields, date);
        if (fault != null) {
            unreadable.add(held(lineNumber, line, fault, fields));
            return;
        }
        rows.add(new NavRow(lineNumber, line,
                Integer.parseInt(fields[NavLayout.SCHEME_CODE]),
                isin(fields[layout.isinGrowth]),
                isin(fields[layout.isinGrowth + 1]),
                fields[layout.name],
                orMissing(fields[layout.name + 1]),
                orMissing(fields[layout.name + 2]),
                new BigDecimal(fields[NavLayout.NAV]),
                date,
                category));
    }

    // The code is the first field and the date the last in both layouts, so they are often still
    // readable in a line that otherwise is not.
    private static HeldLine held(int lineNumber, String line, HoldReason reason, String[] fields) {
        String code = fields[NavLayout.SCHEME_CODE].strip();
        LocalDate date = date(fields[fields.length - 1].strip());
        boolean both = SCHEME_CODE.matcher(code).matches() && date != null;
        return new HeldLine(lineNumber, line, reason,
                both ? Integer.valueOf(code) : null, both ? date : null);
    }

    private static HoldReason fault(String[] fields, LocalDate date) {
        if (!SCHEME_CODE.matcher(fields[NavLayout.SCHEME_CODE]).matches()) {
            return HoldReason.BAD_SCHEME_CODE;
        }
        if (!NAV.matcher(fields[NavLayout.NAV]).matches()) {
            return HoldReason.BAD_NAV;
        }
        return date == null ? HoldReason.BAD_DATE : null;
    }

    /** Null if the text is not a date. */
    private static LocalDate date(String text) {
        if (!DATE_SHAPE.matcher(text).matches()) {
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(text, DATE);
            // The database has no year 0.
            return date.getYear() == 0 ? null : date;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String isin(String text) {
        return ISIN.matcher(text).matches() ? text : null;
    }

    private static String orMissing(String text) {
        return text.isEmpty() ? null : text;
    }
}
