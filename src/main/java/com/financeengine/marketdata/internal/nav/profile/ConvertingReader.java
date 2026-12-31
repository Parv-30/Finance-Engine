package com.financeengine.marketdata.internal.nav.profile;

import com.financeengine.engine.api.PermanentStepException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Optional;
import java.util.regex.Pattern;

/** Rewrites one line at a time, as it is asked for. */
class ConvertingReader extends Reader {

    private static final int FIELD_COUNT = 8;
    private static final Pattern SCHEME_CODE = Pattern.compile("[0-9]{1,9}");
    // As the parser knows a heading, which names the category of the rows below it.
    private static final Pattern HEADING =
            Pattern.compile("\\s*(Open\\s+Ended|Close\\s+Ended|Interval\\s+Fund)\\s+Schemes.*");

    private final ReadingProfile profile;
    private final BufferedReader source;
    private final int columnCount;
    private String line = "";
    private int position;
    private boolean started;

    ConvertingReader(ReadingProfile profile, Reader file) {
        this.profile = profile;
        this.source = new BufferedReader(file);
        this.columnCount = profile.separator().split(profile.headerLine()).length;
    }

    @Override
    public int read(char[] buffer, int offset, int length) throws IOException {
        if (position == line.length() && !nextLine()) {
            return -1;
        }
        int count = Math.min(length, line.length() - position);
        line.getChars(position, position + count, buffer, offset);
        position += count;
        return count;
    }

    @Override
    public void close() throws IOException {
        source.close();
    }

    private boolean nextLine() throws IOException {
        String next = source.readLine();
        if (!started) {
            requireHeader(next);
            next = BuiltInLayout.of(profile.layout()).header();
            started = true;
        } else if (next != null) {
            next = converted(next);
        }
        if (next == null) {
            return false;
        }
        line = next + "\n";
        position = 0;
        return true;
    }

    private void requireHeader(String first) {
        String header = first != null && first.startsWith("\uFEFF") ? first.substring(1) : first;
        if (!profile.headerLine().equals(header)) {
            throw new PermanentStepException("The NAV file does not start with the header line of its profile");
        }
    }

    private String converted(String text) {
        String[] fields = profile.separator().split(text);
        if (fields.length == columnCount) {
            return inBuiltInOrder(fields);
        }
        boolean data = text.indexOf(';') >= 0 || fields.length > 1 && !HEADING.matcher(text).matches();
        return data ? unreadable(fields) : text;
    }

    // A value that holds a semicolon adds a field, so the parser holds the row.
    private String inBuiltInOrder(String[] fields) {
        ReadingProfile.Columns from = profile.columns();
        ReadingProfile.Columns to = BuiltInLayout.of(profile.layout()).columns();
        String[] row = new String[FIELD_COUNT];
        row[to.schemeCode() - 1] = fields[from.schemeCode() - 1];
        row[to.isinGrowth() - 1] = fields[from.isinGrowth() - 1];
        row[to.isinReinvestment() - 1] = fields[from.isinReinvestment() - 1];
        row[to.name() - 1] = fields[from.name() - 1];
        row[to.plan() - 1] = fields[from.plan() - 1];
        row[to.option() - 1] = fields[from.option() - 1];
        row[to.nav() - 1] = fields[from.nav() - 1];
        row[to.date() - 1] = profile.builtInDate(fields[from.date() - 1]);
        return String.join(";", row);
    }

    /**
     * A line the parser must hold and not read, so never eight fields. The parser takes the fund and date
     * of a held line from its first and last field, and a purchase waits on them. Where the profile's
     * columns do not say both, the first field is empty, so that no other value is taken for a code.
     */
    private String unreadable(String[] fields) {
        Optional<String> code = profile.schemeCodeOf(fields).filter(text -> SCHEME_CODE.matcher(text).matches());
        Optional<String> date = profile.dateOf(fields)
                .map(text -> profile.builtInDate(text).strip())
                .filter(text -> NavDateFormat.DD_MMM_YYYY.parse(text).isPresent());
        boolean both = code.isPresent() && date.isPresent();
        String start = (both ? code.get() : "") + ";" + String.join(";", fields);
        String end = both ? ";" + date.get() : "";
        boolean eight = (start + end).split(";", -1).length == FIELD_COUNT;
        return start + (eight ? ";" : "") + end;
    }
}
