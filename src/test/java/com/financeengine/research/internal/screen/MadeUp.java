package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.calc.MarketPrice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static com.financeengine.research.internal.calc.FigureItem.*;

/** Made-up companies and figures, standing in for filings and marketdata. Money is in crore. */
final class MadeUp {

    static final LocalDate Y = LocalDate.of(2026, 3, 31);
    static final LocalDate Y1 = LocalDate.of(2025, 3, 31);
    static final LocalDate Y3 = LocalDate.of(2023, 3, 31);
    static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);

    private MadeUp() {
    }

    static Company company(String name, Industry industry) {
        return new Company(UUID.randomUUID(), name, industry, ListingStatus.LISTED, List.of());
    }

    /** What is stored about one company, changed freely by a test. */
    static final class Books {
        private final Map<LocalDate, Map<FigureItem, BigDecimal>> years = new TreeMap<>();
        private final Map<LocalDate, UUID> ids = new TreeMap<>();
        private final Map<LocalDate, LocalDate> knownFrom = new TreeMap<>();
        String close = "345.60";
        LocalDate priceDate = AS_OF;
        boolean held;

        Books set(LocalDate year, FigureItem item, String value) {
            boolean unscaled = item == EPS_BASIC || item == SHARES_OUTSTANDING;
            BigDecimal number = new BigDecimal(value);
            years.computeIfAbsent(year, key -> new EnumMap<>(FigureItem.class))
                    .put(item, unscaled ? number : number.movePointRight(7));
            ids.computeIfAbsent(year, key -> UUID.randomUUID());
            knownFrom.putIfAbsent(year, year.plusMonths(2));
            return this;
        }

        Books without(LocalDate year, FigureItem item) {
            years.get(year).remove(item);
            return this;
        }

        Books knownFrom(LocalDate year, LocalDate date) {
            knownFrom.put(year, date);
            return this;
        }

        UUID id(LocalDate year) {
            return ids.get(year);
        }

        CompanyFacts.Facts facts() {
            List<CompanyFacts.StatementFigures> statements = new ArrayList<>();
            years.forEach((end, values) -> statements.add(new CompanyFacts.StatementFigures(
                    ids.get(end), knownFrom.get(end), new AnnualFigures(end, Optional.empty(), values))));
            Optional<MarketPrice> price = Optional.ofNullable(close).map(value -> new MarketPrice(
                    priceDate, new BigDecimal(value), from -> Optional.of(BigDecimal.ONE)));
            return new CompanyFacts.Facts(List.of(), statements, price, held, false);
        }
    }

    /** The general example of RFC 0005: 75, 65, 93.75 and 53.75, overall 72.38. */
    static Books general() {
        Books books = new Books();
        books.set(Y3, REVENUE, "1000").set(Y3, PROFIT_AFTER_TAX, "100");
        books.set(Y1, EQUITY, "828").set(Y1, BORROWINGS_LONG, "150")
                .set(Y1, BORROWINGS_SHORT, "57").set(Y1, REVENUE, "1200");
        books.set(Y, REVENUE, "1331").set(Y, FINANCE_COSTS, "27").set(Y, PROFIT_BEFORE_TAX, "243")
                .set(Y, PROFIT_AFTER_TAX, "172.8").set(Y, PROFIT_OWNERS, "172.8")
                .set(Y, EQUITY, "900").set(Y, BORROWINGS_LONG, "200")
                .set(Y, BORROWINGS_SHORT, "25").set(Y, SHARES_OUTSTANDING, "100000000")
                .set(Y, EPS_BASIC, "17.28").set(Y, OPERATING_CASH_FLOW, "150");
        return books;
    }
}
