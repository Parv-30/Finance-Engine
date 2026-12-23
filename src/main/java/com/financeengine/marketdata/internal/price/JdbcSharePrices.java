package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

final class JdbcSharePrices implements SharePrices {

    private final PriceStore store;
    private final PriceProperties properties;
    private final Clock clock;

    JdbcSharePrices(PriceStore store, PriceProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Optional<Price> latest(List<String> isins, LocalDate asOf) {
        return Adjustments.latest(store.closes(isins, asOf), asOf);
    }

    @Override
    public PriceSeries series(List<String> isins, LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), properties.zone());
        return Adjustments.series(store.closes(isins, to), store.actions(isins), from, to, today,
                properties.jumpPercent());
    }

    @Override
    public Optional<BigDecimal> perShareFactor(List<String> isins, LocalDate from, LocalDate to) {
        return Adjustments.perShareFactor(store.actions(isins), from, to);
    }
}
