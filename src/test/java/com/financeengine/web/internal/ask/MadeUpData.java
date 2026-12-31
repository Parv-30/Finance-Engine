package com.financeengine.web.internal.ask;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.Explanation;
import com.financeengine.research.api.Explanations;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.PricePoint;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** Every module's interface, answering with made-up companies and funds. */
class MadeUpData {

    static final UUID STEEL = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID BANK = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID POWER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    static final UUID STATEMENT = UUID.fromString("00000000-0000-0000-0000-000000000010");
    static final UUID DOCUMENT = UUID.fromString("00000000-0000-0000-0000-000000000020");
    static final LocalDate TODAY = LocalDate.of(2026, 6, 30);
    static final LocalDate YEAR_END = LocalDate.of(2026, 3, 31);
    static final Scheme FLEXI_DIRECT = new Scheme(100001, "Gamma Flexi Cap Fund", "Direct", "Growth", "XX1");
    static final Scheme FLEXI_REGULAR = new Scheme(100002, "Gamma Flexi Cap Fund", "Regular", "Growth", "XX2");
    static final Scheme LIQUID = new Scheme(100003, "Delta Liquid Fund", "Direct", "Growth", "XX3");

    final Companies companies = mock(Companies.class);
    final CompanyScores scores = mock(CompanyScores.class);
    final Explanations explanations = mock(Explanations.class);
    final Financials financials = mock(Financials.class);
    final StatementReview statements = mock(StatementReview.class);
    final ReportNotes notes = mock(ReportNotes.class);
    final SharePrices prices = mock(SharePrices.class);
    final PriceReview priceReview = mock(PriceReview.class);
    final NavHistory navs = mock(NavHistory.class);
    final NavStatus navStatus = mock(NavStatus.class);
    final FundRankings rankings = mock(FundRankings.class);
    final Portfolio portfolio = mock(Portfolio.class);

    MadeUpData() {
        company(STEEL, "Alpha Steel Limited", "XS1");
        company(BANK, "Alpha Bank Limited", "XB1");
        company(POWER, "Beta Power Ltd", "XP1");
        when(companies.all()).thenAnswer(any -> List.of(companies.company(BANK).orElseThrow(),
                companies.company(STEEL).orElseThrow(), companies.company(POWER).orElseThrow()));
        statementOfSteel();
        scoreOfSteel();
        when(prices.latest(List.of("XS1"), TODAY))
                .thenReturn(Optional.of(new Price(LocalDate.of(2026, 6, 29), new BigDecimal("345.60"))));
        when(notes.notes(STEEL)).thenReturn(List.of(new ReportNote(UUID.randomUUID(), DOCUMENT,
                "Court case", "A claim of made-up size is pending.", 88, "A court case is open.", "model",
                "v1", Instant.parse("2026-05-21T10:00:00Z"), 0)));
        funds();
        when(portfolio.summary()).thenReturn(new PortfolioSummary(
                List.of(new FundSummary(100001, new BigDecimal("12.345"), LocalDate.of(2026, 6, 29),
                        figures("1000.00", "1100.00", "100.00", "9.50"), List.of())),
                figures("1000.00", "1100.00", "100.00", "9.50")));
        when(navStatus.summary()).thenReturn(new NavSummary(Optional.of(LocalDate.of(2026, 6, 28)),
                Optional.of(LocalDate.of(2026, 6, 29)), 3, 300, 7));
        when(statements.held(anyInt())).thenReturn(List.of());
        when(priceReview.rows(anyInt())).thenReturn(List.of());
    }

    AnnotationConfigApplicationContext context() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        Map<String, Object> beans = Map.ofEntries(Map.entry("companies", companies),
                Map.entry("scores", scores), Map.entry("explanations", explanations),
                Map.entry("financials", financials), Map.entry("statements", statements),
                Map.entry("notes", notes), Map.entry("prices", prices),
                Map.entry("priceReview", priceReview), Map.entry("navs", navs),
                Map.entry("navStatus", navStatus), Map.entry("rankings", rankings),
                Map.entry("portfolio", portfolio),
                Map.entry("clock", Clock.fixed(Instant.parse("2026-06-30T09:00:00Z"), ZoneOffset.UTC)));
        context.addBeanFactoryPostProcessor(factory -> beans.forEach(factory::registerSingleton));
        context.scan("com.financeengine.web.internal.ask");
        context.refresh();
        return context;
    }

    private void company(UUID id, String name, String isin) {
        when(companies.company(id)).thenReturn(Optional.of(
                new Company(id, name, Industry.GENERAL, ListingStatus.LISTED, List.of(isin))));
    }

    private void statementOfSteel() {
        Map<Item, BigDecimal> rupees = Map.of(Item.REVENUE, new BigDecimal("50000000"),
                Item.PROFIT_AFTER_TAX, new BigDecimal("12340000000"), Item.BORROWINGS_LONG,
                new BigDecimal("700"), Item.TOTAL_ASSETS, new BigDecimal("900"));
        when(financials.annual(STEEL, Basis.CONSOLIDATED, TODAY)).thenReturn(List.of(new Statement(STATEMENT,
                YEAR_END, Basis.CONSOLIDATED, 1, true, "INR", false, LocalDate.of(2026, 5, 20), rupees)));
        when(statements.statements(any(), anyInt())).thenReturn(List.of());
        when(statements.statements(org.mockito.ArgumentMatchers.eq(STEEL), anyInt()))
                .thenReturn(List.of(new StatementRecord(STATEMENT, STEEL, YEAR_END, 12, Basis.CONSOLIDATED, 1,
                        true, "INR", new BigDecimal("10000000"), DOCUMENT, StatementOrigin.SHEET,
                        LocalDate.of(2026, 5, 20), Instant.parse("2026-05-21T00:00:00Z"),
                        StatementStatus.ACCEPTED, List.of(), null,
                        List.of(new FigureRecord(Item.PROFIT_AFTER_TAX, new BigDecimal("1234"), 142, null, null),
                                new FigureRecord(Item.REVENUE, BigDecimal.ONE, null, "Revenue", "FY2026")))));
    }

    private void scoreOfSteel() {
        when(scores.score(STEEL, TODAY)).thenReturn(Optional.of(new CompanyScore(Industry.GENERAL,
                Optional.of(FiguresBasis.CONSOLIDATED), Optional.of(YEAR_END), List.of(STATEMENT),
                Optional.of(new PricePoint(LocalDate.of(2026, 6, 29), new BigDecimal("345.60"))), List.of(),
                Map.of(Component.QUALITY, new BigDecimal("75.00")), Optional.of(new BigDecimal("61.50")), 4, 8,
                Set.of(CompanyWarning.HIGH_DEBT), false, false, false, Optional.empty())));
        when(explanations.latest(STEEL)).thenReturn(Optional.of(new Explanation(STEEL, TODAY,
                "Made-up words about the company.", "model", Instant.parse("2026-06-01T00:00:00Z"), false)));
    }

    private void funds() {
        List<Scheme> all = List.of(FLEXI_DIRECT, FLEXI_REGULAR, LIQUID);
        when(navs.search(any(), anyInt())).thenAnswer(call -> {
            String text = call.<String>getArgument(0).toLowerCase();
            return all.stream().filter(one -> one.name().toLowerCase().contains(text)
                    || String.valueOf(one.schemeCode()).equals(text)).toList();
        });
        for (Scheme scheme : all) {
            when(navs.scheme(scheme.schemeCode())).thenReturn(Optional.of(scheme));
        }
        when(navs.latest(100001)).thenReturn(Optional.of(
                new NavPoint(LocalDate.of(2026, 6, 29), new BigDecimal("89.1234"))));
        RankedFund ranked = new RankedFund(1, 100001, "Gamma Flexi Cap Fund", "Flexi Cap", 3, 40,
                new BigDecimal("81.25"), new BigDecimal("14.00"), new BigDecimal("12.00"),
                new BigDecimal("-20.00"), new BigDecimal("100.00"), null, null, null, null);
        when(rankings.top(any(), any(), anyInt())).thenAnswer(call -> {
            FundGroup group = call.getArgument(0);
            Optional<String> category = call.getArgument(1);
            boolean equity = group == FundGroup.EQUITY;
            return new Ranking(RankingState.READY, LocalDate.of(2026, 6, 29),
                    equity ? List.of("Mid Cap", "Large & Mid Cap", "Flexi Cap") : List.of(), Map.of(), 0,
                    equity && category.map("Flexi Cap"::equals).orElse(true) ? List.of(ranked) : List.of());
        });
    }

    private static Figures figures(String invested, String value, String gain, String xirr) {
        return new Figures(new BigDecimal(invested), BigDecimal.ZERO, new BigDecimal(value),
                new BigDecimal(gain), new BigDecimal(xirr), false, BigDecimal.ZERO, null);
    }
}
