package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

/** One line of a sheet. Each field must match its shape exactly, as the file is untrusted. */
record SheetLine(Key key, Heading heading, Item item, SheetFigure figure) {

    /** What makes a statement within a file. */
    record Key(String isin, LocalDate periodEnd, Basis basis) {
    }

    /** What every line of one statement must agree on. */
    record Heading(Boolean audited, BigDecimal unitScale, String documentSha256, LocalDate publishedOn) {
    }

    private static final int FIELD_COUNT = 10;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    private static final Pattern DATE = Pattern.compile("(19|20)[0-9]{2}-[0-9]{2}-[0-9]{2}");
    // One rupee up to a thousand million, in powers of ten.
    private static final Pattern UNIT_SCALE = Pattern.compile("10{0,9}");
    // No exponent or separators, and short enough that no enormous number can be made.
    private static final Pattern VALUE = Pattern.compile("-?[0-9]{1,20}(\\.[0-9]{1,10})?");
    private static final Pattern PAGE = Pattern.compile("[1-9][0-9]{0,5}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    /** @throws IllegalArgumentException with the fault, without the text of the line */
    static SheetLine parse(String line) {
        String[] fields = line.split(",", -1);
        require(fields.length == FIELD_COUNT, "wrong field count");
        Key key = new Key(
                matching(ISIN, fields[0], "isin is not an ISIN"),
                date(fields[1], "period_end"),
                basis(fields[2]));
        Boolean audited = audited(fields[3]);
        BigDecimal unitScale = new BigDecimal(
                matching(UNIT_SCALE, fields[4], "unit_scale is not a power of ten up to 1000000000"));
        Item item = Item.ofCode(fields[5])
                .orElseThrow(() -> new IllegalArgumentException("item is not a known item"));
        BigDecimal value = value(item, fields[6]);
        int page = Integer.parseInt(matching(PAGE, fields[7], "page is not a page number"));
        String sha256 = matching(SHA_256, fields[8], "document_sha256 is not a SHA-256 in lower case hex");
        LocalDate publishedOn = fields[9].isEmpty() ? null : date(fields[9], "published_on");
        require(publishedOn == null || publishedOn.isAfter(key.periodEnd()),
                "published_on is not after period_end");
        return new SheetLine(key, new Heading(audited, unitScale, sha256, publishedOn), item,
                new SheetFigure(value, page));
    }

    private static void require(boolean holds, String fault) {
        if (!holds) {
            throw new IllegalArgumentException(fault);
        }
    }

    private static String matching(Pattern shape, String field, String fault) {
        require(shape.matcher(field).matches(), fault);
        return field;
    }

    private static LocalDate date(String field, String name) {
        String fault = name + " is not a date as yyyy-mm-dd";
        matching(DATE, field, fault);
        try {
            return LocalDate.parse(field);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(fault, e);
        }
    }

    private static Basis basis(String field) {
        for (Basis basis : Basis.values()) {
            if (basis.name().equals(field)) {
                return basis;
            }
        }
        throw new IllegalArgumentException("basis is not STANDALONE or CONSOLIDATED");
    }

    private static Boolean audited(String field) {
        return switch (field.toLowerCase(Locale.ROOT)) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            case "unknown" -> null;
            default -> throw new IllegalArgumentException("audited is not true, false or unknown");
        };
    }

    private static BigDecimal value(Item item, String field) {
        BigDecimal value = new BigDecimal(matching(VALUE, field, "value is not a plain decimal"));
        if (item.kind() == Item.Kind.COUNT) {
            require(value.signum() >= 0 && value.stripTrailingZeros().scale() <= 0,
                    "value is not a whole count");
        }
        return value;
    }
}
