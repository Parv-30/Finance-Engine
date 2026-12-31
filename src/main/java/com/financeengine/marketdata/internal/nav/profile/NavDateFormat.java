package com.financeengine.marketdata.internal.nav.profile;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The date formats a profile may name. A month before its day is left out, as such a date can be read
 * as another day. The names are stored.
 */
public enum NavDateFormat {

    /** The format of the built-in layouts. */
    DD_MMM_YYYY("dd-MMM-uuuu", "[0-9]{2}-[A-Za-z]{3}-[0-9]{4}"),
    DD_MMM_YYYY_SLASH("dd/MMM/uuuu", "[0-9]{2}/[A-Za-z]{3}/[0-9]{4}"),
    DD_MMM_YYYY_SPACE("dd MMM uuuu", "[0-9]{2} [A-Za-z]{3} [0-9]{4}"),
    DD_MM_YYYY_DASH("dd-MM-uuuu", "[0-9]{2}-[0-9]{2}-[0-9]{4}"),
    DD_MM_YYYY_SLASH("dd/MM/uuuu", "[0-9]{2}/[0-9]{2}/[0-9]{4}"),
    DD_MM_YYYY_DOT("dd.MM.uuuu", "[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}"),
    ISO("uuuu-MM-dd", "[0-9]{4}-[0-9]{2}-[0-9]{2}"),
    YYYY_MM_DD_SLASH("uuuu/MM/dd", "[0-9]{4}/[0-9]{2}/[0-9]{2}");

    private final DateTimeFormatter formatter;
    private final Pattern shape;

    NavDateFormat(String pattern, String shape) {
        this.formatter = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
        this.shape = Pattern.compile(shape);
    }

    /** Empty unless the text is exactly a date of this format. */
    public Optional<LocalDate> parse(String text) {
        if (!shape.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(text, formatter));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    String format(LocalDate date) {
        return formatter.format(date);
    }
}
