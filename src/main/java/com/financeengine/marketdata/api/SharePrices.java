package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Imported share prices of one company, asked for by all the ISINs it has had. */
public interface SharePrices {

    /** The last price dated on or before asOf. */
    Optional<Price> latest(List<String> isins, LocalDate asOf);

    /** Both dates are included. */
    PriceSeries series(List<String> isins, LocalDate from, LocalDate to);

    /**
     * What to multiply a per share figure dated {@code from} by, to compare it with a price dated
     * {@code to}; empty if the series breaks between them.
     */
    Optional<BigDecimal> perShareFactor(List<String> isins, LocalDate from, LocalDate to);
}
