package com.financeengine.marketdata.internal.price;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** {@code isin,trade_date,close,source}, without quoting. */
final class SimplePriceLayout implements PriceLayout {

    private static final String HEADER = "isin,trade_date,close,source";
    // No sign, exponent, or thousands separator: any of them suggests a file made some other way.
    private static final Pattern CLOSE = Pattern.compile("[0-9]{1,12}(\\.[0-9]{1,8})?");

    @Override
    public boolean matches(String header) {
        return HEADER.equals(header);
    }

    @Override
    public PriceRow read(String line, int lineNumber) {
        String[] fields = line.split(",", -1);
        require(fields.length == 4, "not four fields");
        require(line.indexOf('"') < 0, "quoted fields are not read");
        require(Isins.isWellFormed(fields[0]), "not an ISIN");
        LocalDate date = date(fields[1]);
        require(CLOSE.matcher(fields[2]).matches(), "close is not a plain number");
        BigDecimal close = new BigDecimal(fields[2]);
        require(close.signum() > 0, "close is not above zero");
        require(!fields[3].isBlank(), "no source");
        return new PriceRow(fields[0], date, close, lineNumber, line);
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("trade_date is not a date written yyyy-mm-dd");
        }
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new IllegalArgumentException(reason);
        }
    }
}
