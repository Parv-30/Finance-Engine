package com.financeengine.filings.internal.extract;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** The shapes of printed figures. */
final class Figures {

    private static final Pattern NUMERIC = Pattern.compile("\\(?[-\u2013\u2014\u2212]?\\d[\\d,]*(\\.\\d+)?\\)?");
    private static final Pattern DASH = Pattern.compile("[-\u2013\u2014\u2212]+");
    // Indian grouping, western grouping, or none. Anything else is not trusted.
    private static final Pattern GROUPED = Pattern.compile(
            "(\\d{1,2}(,\\d{2})*,\\d{3}|\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?");
    private static final Pattern YEAR = Pattern.compile("(19|20)\\d\\d");
    private static final Pattern NOTE_NUMBER = Pattern.compile("\\d{1,2}(\\.\\d)?\\(?[a-z]?\\)?");

    private static final Pattern IDENTIFIER = Pattern.compile("0\\d+");

    private Figures() {
    }

    static boolean isNumeric(String token) {
        return NUMERIC.matcher(token).matches();
    }

    /** A number with a leading zero, such as a director's, is no amount. */
    static boolean isIdentifier(String token) {
        return IDENTIFIER.matcher(token).matches();
    }

    static boolean isDash(String token) {
        return DASH.matcher(token).matches();
    }

    static boolean isCell(String token) {
        return isNumeric(token) || isDash(token);
    }

    static boolean isBareYear(String token) {
        return YEAR.matcher(token).matches();
    }

    static boolean isNoteNumber(String token) {
        return NOTE_NUMBER.matcher(token).matches();
    }

    /**
     * Empty for a blank, a dash and anything that is not a well formed number: unknown. A dash before
     * a figure may be a minus sign or a nil beside it, so only brackets are taken as negative.
     */
    static Optional<BigDecimal> value(String token) {
        if (token == null) {
            return Optional.empty();
        }
        boolean bracketed = token.startsWith("(") && token.endsWith(")");
        String digits = bracketed ? token.substring(1, token.length() - 1) : token;
        if (!GROUPED.matcher(digits).matches()) {
            return Optional.empty();
        }
        BigDecimal value = new BigDecimal(digits.replace(",", ""));
        return Optional.of(bracketed ? value.negate() : value);
    }

    static boolean isMalformed(String token) {
        return token != null && !isDash(token) && value(token).isEmpty();
    }
}
