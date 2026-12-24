package com.financeengine.web.internal.prices;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.HeldPrice;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.marketdata.api.PriceFileResult;
import com.financeengine.marketdata.api.PriceImport;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stands in for prices and the list of companies: remembers what it was asked. Made-up values. */
class StandInPrices implements PriceAdmin, PriceReview, SharePrices, Companies {

    static final UUID COMPANY = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final String FIRST_ISIN = "XX0000000001";
    static final String SECOND_ISIN = "XX0000000002";
    static final Instant AT = Instant.parse("2026-12-23T01:00:00Z");

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    List<CorporateAction> actions = new ArrayList<>();

    static CorporateAction action(long id, LocalDate exDate) {
        return new CorporateAction(id, FIRST_ISIN, exDate, ActionKind.SPLIT, new BigDecimal("10"),
                new BigDecimal("2"), null, null, "https://example.test/notice", AT, null);
    }

    @Override
    public PriceImport importInbox() {
        take("import");
        return new PriceImport(List.of(new PriceFileResult("a.csv", 2, 1, 3, null),
                new PriceFileResult("b.csv", 0, 0, 0, "the file is not UTF-8 text")));
    }

    @Override
    public List<CorporateAction> actions(List<String> isins) {
        take(isins);
        return actions;
    }

    @Override
    public CorporateAction addAction(NewCorporateAction action) {
        take(action);
        return new CorporateAction(7, action.isin(), action.exDate(), action.kind(), action.ratioFrom(),
                action.ratioTo(), action.newIsin(), action.factor(), action.sourceUrl(), AT, null);
    }

    @Override
    public CorporateAction cancelAction(long id) {
        take("cancel " + id);
        return new CorporateAction(id, FIRST_ISIN, LocalDate.of(2025, 1, 2), ActionKind.RIGHTS, null, null,
                SECOND_ISIN, new BigDecimal("0.00000001"), "https://example.test/notice", AT, AT);
    }

    @Override
    public List<HeldPrice> rows(int limit) {
        take(limit);
        return List.of(new HeldPrice(3, "made-up reason", "abc", "a.csv", 7, "a row", AT, null, true));
    }

    @Override
    public void accept(long id) {
        take("accept " + id);
    }

    @Override
    public void reject(long id) {
        take("reject " + id);
    }

    @Override
    public Optional<Price> latest(List<String> isins, LocalDate asOf) {
        throw new UnsupportedOperationException();
    }

    @Override
    public PriceSeries series(List<String> isins, LocalDate from, LocalDate to) {
        take(List.of(isins, from, to));
        return new PriceSeries(List.of(
                new PricePoint(LocalDate.of(2025, 1, 1), new BigDecimal("1E+3"), null),
                new PricePoint(LocalDate.of(2025, 1, 2), new BigDecimal("345.60"), new BigDecimal("69.120"))),
                List.of(LocalDate.of(2025, 1, 2)), List.of(LocalDate.of(2025, 1, 3)));
    }

    @Override
    public Optional<BigDecimal> perShareFactor(List<String> isins, LocalDate from, LocalDate to) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<Company> all() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Company> company(UUID id) {
        return COMPANY.equals(id)
                ? Optional.of(new Company(COMPANY, "Alpha", Industry.GENERAL, ListingStatus.LISTED,
                        List.of(FIRST_ISIN, SECOND_ISIN)))
                : Optional.empty();
    }

    private void take(Object value) {
        if (failure != null) {
            throw failure;
        }
        received.add(value);
    }
}
