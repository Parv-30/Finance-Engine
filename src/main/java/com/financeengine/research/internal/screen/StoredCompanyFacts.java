package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.calc.MarketPrice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The facts of a company from the accepted statements of filings and the stored prices of
 * marketdata.
 *
 * <p>For a past date, statements are those known on it. Everything else is as recorded now:
 * <ul>
 * <li>A held price is not stored, so it is not seen: the last stored close stands, and is marked
 * stale by age like any other. A price the owner later accepts changes past scores too; saved
 * shortlists keep what they were saved with.
 * <li>A corporate action applies by its ex date, whenever it was recorded. One that was never
 * recorded leaves per share values unadjusted; it shows only as the warning for an unexplained
 * jump between the latest period end and the date asked for.
 * <li>A held statement raises its warning whatever the date.
 * </ul>
 */
class StoredCompanyFacts implements CompanyFacts {

    /** How far to look for an unexplained price jump when there is no statement. */
    private static final int YEARS_WITHOUT_STATEMENTS = 1;

    private final Financials financials;
    private final StatementReview statements;
    private final SharePrices prices;

    StoredCompanyFacts(Financials financials, StatementReview statements, SharePrices prices) {
        this.financials = financials;
        this.statements = statements;
        this.prices = prices;
    }

    @Override
    public Facts of(Company company, LocalDate asOf) {
        Map<UUID, LocalDate> published = publicationDays(company.id());
        List<StatementFigures> consolidated = annual(company, Basis.CONSOLIDATED, asOf, published);
        List<StatementFigures> standalone = annual(company, Basis.STANDALONE, asOf, published);
        LocalDate latestEnd = latestEnd(consolidated.isEmpty() ? standalone : consolidated)
                .orElse(asOf.minusYears(YEARS_WITHOUT_STATEMENTS));
        return new Facts(consolidated, standalone, price(company.isins(), asOf),
                financials.hasHeld(company.id()),
                possibleMissingAction(company.isins(), latestEnd, asOf));
    }

    /**
     * Only the days the source gave. {@link Statement#knownFrom()} falls back to the day of loading,
     * which would misplace the earnings per share adjustment.
     */
    private Map<UUID, LocalDate> publicationDays(UUID companyId) {
        Map<UUID, LocalDate> days = new HashMap<>();
        for (StatementRecord record : statements.statements(companyId, Integer.MAX_VALUE)) {
            if (record.publishedOn() != null) {
                days.put(record.id(), record.publishedOn());
            }
        }
        return days;
    }

    private List<StatementFigures> annual(Company company, Basis basis, LocalDate asOf,
            Map<UUID, LocalDate> published) {
        return financials.annual(company.id(), basis, asOf).stream()
                .map(statement -> new StatementFigures(statement.id(), statement.knownFrom(),
                        new AnnualFigures(statement.periodEnd(),
                                Optional.ofNullable(published.get(statement.id())),
                                figures(company.industry(), statement.rupees()))))
                .toList();
    }

    /** An absent item is left out. A lender's revenue is its interest earned. */
    private static Map<FigureItem, BigDecimal> figures(Industry industry,
            Map<Item, BigDecimal> rupees) {
        Map<FigureItem, BigDecimal> figures = new EnumMap<>(FigureItem.class);
        for (FigureItem item : FigureItem.values()) {
            BigDecimal value = rupees.get(Item.valueOf(item.name()));
            if (value != null) {
                figures.put(item, value);
            }
        }
        BigDecimal interest = rupees.get(Item.INTEREST_EARNED);
        boolean lender = industry == Industry.BANK || industry == Industry.NBFC;
        if (lender && interest != null) {
            figures.putIfAbsent(FigureItem.REVENUE, interest);
        }
        return figures;
    }

    private static Optional<LocalDate> latestEnd(List<StatementFigures> used) {
        return used.stream()
                .map(statement -> statement.figures().periodEnd())
                .max(Comparator.naturalOrder());
    }

    private Optional<MarketPrice> price(List<String> isins, LocalDate asOf) {
        if (isins.isEmpty()) {
            return Optional.empty();
        }
        return prices.latest(isins, asOf)
                .map(price -> new MarketPrice(price.date(), price.close(),
                        from -> prices.perShareFactor(isins, from, price.date())));
    }

    private boolean possibleMissingAction(List<String> isins, LocalDate from, LocalDate to) {
        return !isins.isEmpty() && !prices.series(isins, from, to).suspectDates().isEmpty();
    }
}
