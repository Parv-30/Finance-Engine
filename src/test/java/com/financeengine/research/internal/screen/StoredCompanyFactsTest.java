package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.screen.MadeUp.AS_OF;
import static com.financeengine.research.internal.screen.MadeUp.Y;
import static com.financeengine.research.internal.screen.MadeUp.Y1;
import static com.financeengine.research.internal.screen.MadeUp.Y3;
import static com.financeengine.research.internal.screen.MadeUp.company;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.calc.MarketPrice;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class StoredCompanyFactsTest {

    private static final List<String> ISINS = List.of("XX0000000001", "XX0000000002");
    private static final LocalDate PUBLISHED = LocalDate.of(2026, 5, 20);

    private final Financials financials = mock(Financials.class);
    private final StatementReview review = mock(StatementReview.class);
    private final SharePrices prices = mock(SharePrices.class);
    private final StoredCompanyFacts facts = new StoredCompanyFacts(financials, review, prices);

    private final List<StatementRecord> records = new ArrayList<>();
    private Company company = listed(Industry.GENERAL, ISINS);

    @BeforeEach
    void nothingStored() {
        when(prices.series(any(), any(), any()))
                .thenReturn(new PriceSeries(List.of(), List.of(), List.of()));
    }

    private static Company listed(Industry industry, List<String> isins) {
        Company made = company("Made Up", industry);
        return new Company(made.id(), made.name(), industry, ListingStatus.LISTED, isins);
    }

    private static Statement statement(LocalDate end, Basis basis, LocalDate knownFrom,
            Map<Item, BigDecimal> rupees) {
        return new Statement(UUID.randomUUID(), end, basis, 1, true, "INR", false, knownFrom,
                rupees);
    }

    private void accepted(Basis basis, Statement... statements) {
        when(financials.annual(company.id(), basis, AS_OF)).thenReturn(List.of(statements));
    }

    private void stored(Statement statement, LocalDate publishedOn) {
        records.add(new StatementRecord(statement.id(), company.id(), statement.periodEnd(), 12,
                statement.basis(), 1, true, "INR", BigDecimal.ONE, UUID.randomUUID(),
                StatementOrigin.SHEET, publishedOn, Instant.EPOCH, StatementStatus.ACCEPTED,
                List.of(), null, List.of()));
        when(review.statements(company.id(), Integer.MAX_VALUE)).thenReturn(records);
    }

    private static BigDecimal number(String value) {
        return new BigDecimal(value);
    }

    private CompanyFacts.Facts read() {
        return facts.of(company, AS_OF);
    }

    @Test
    void acceptedStatementsOfEachBasisAsKnownOnTheDateAreRead() {
        Statement group = statement(Y, Basis.CONSOLIDATED, PUBLISHED,
                Map.of(Item.REVENUE, number("13310000000"), Item.EPS_BASIC, number("17.28"),
                        Item.TAX, number("5")));
        Statement own = statement(Y, Basis.STANDALONE, PUBLISHED, Map.of());
        accepted(Basis.CONSOLIDATED, group);
        accepted(Basis.STANDALONE, own);

        CompanyFacts.Facts found = read();

        assertThat(found.consolidated()).containsExactly(new CompanyFacts.StatementFigures(
                group.id(), PUBLISHED, new AnnualFigures(Y, Optional.empty(),
                        Map.of(FigureItem.REVENUE, number("13310000000"),
                                FigureItem.EPS_BASIC, number("17.28")))));
        assertThat(found.standalone()).extracting(CompanyFacts.StatementFigures::statementId)
                .containsExactly(own.id());
        // an absent item stays unknown
        assertThat(found.standalone().getFirst().figures().values()).isEmpty();
    }

    @Test
    void thePublicationDayIsTheOneGivenAndNeverTheDayOfLoading() {
        Statement given = statement(Y, Basis.STANDALONE, PUBLISHED, Map.of());
        Statement loaded = statement(Y1, Basis.STANDALONE, LocalDate.of(2026, 6, 1), Map.of());
        accepted(Basis.STANDALONE, loaded, given);
        stored(given, PUBLISHED);
        stored(loaded, null);

        assertThat(read().standalone())
                .extracting(found -> found.figures().publishedOn())
                .containsExactly(Optional.empty(), Optional.of(PUBLISHED));
    }

    @ParameterizedTest
    @EnumSource(value = Industry.class, names = {"BANK", "NBFC"})
    void aLenderWithoutRevenueHasItsInterestEarnedAsRevenue(Industry industry) {
        company = listed(industry, ISINS);
        accepted(Basis.STANDALONE,
                statement(Y1, Basis.STANDALONE, PUBLISHED,
                        Map.of(Item.INTEREST_EARNED, number("900"))),
                statement(Y, Basis.STANDALONE, PUBLISHED,
                        Map.of(Item.REVENUE, number("1000"), Item.INTEREST_EARNED, number("950"))));

        assertThat(read().standalone())
                .extracting(found -> found.figures().values().get(FigureItem.REVENUE))
                .containsExactly(number("900"), number("1000"));
    }

    @Test
    void interestEarnedIsNotRevenueForAnyoneElseAndNothingBecomesZero() {
        accepted(Basis.STANDALONE, statement(Y, Basis.STANDALONE, PUBLISHED,
                Map.of(Item.INTEREST_EARNED, number("900"))));

        assertThat(read().standalone().getFirst().figures().values()).isEmpty();
    }

    @Test
    void thePriceIsTheLastOnOrBeforeTheDateWithFactorsUpToItsOwnDate() {
        LocalDate traded = AS_OF.minusDays(2);
        when(prices.latest(ISINS, AS_OF))
                .thenReturn(Optional.of(new Price(traded, number("345.60"))));
        when(prices.perShareFactor(ISINS, Y, traded)).thenReturn(Optional.of(number("0.5")));
        when(prices.perShareFactor(ISINS, Y1, traded)).thenReturn(Optional.empty());

        MarketPrice price = read().price().orElseThrow();

        assertThat(price.date()).isEqualTo(traded);
        assertThat(price.close()).isEqualByComparingTo("345.60");
        assertThat(price.perShareFactorFrom().apply(Y)).contains(number("0.5"));
        assertThat(price.perShareFactorFrom().apply(Y1)).isEmpty();
    }

    @Test
    void aPossibleMissingActionIsLookedForFromTheLatestPeriodEndUsedUpToTheDate() {
        accepted(Basis.CONSOLIDATED, statement(Y3, Basis.CONSOLIDATED, PUBLISHED, Map.of()),
                statement(Y1, Basis.CONSOLIDATED, PUBLISHED, Map.of()));
        accepted(Basis.STANDALONE, statement(Y, Basis.STANDALONE, PUBLISHED, Map.of()));
        when(prices.series(ISINS, Y1, AS_OF)).thenReturn(
                new PriceSeries(List.of(), List.of(), List.of(LocalDate.of(2025, 8, 1))));

        assertThat(read().possibleMissingAction()).isTrue();
        verify(prices).series(ISINS, Y1, AS_OF);
    }

    @Test
    void withoutStatementsTheLastYearOfPricesIsLookedAt() {
        assertThat(read().possibleMissingAction()).isFalse();
        verify(prices).series(ISINS, AS_OF.minusYears(1), AS_OF);
    }

    @Test
    void aHeldStatementIsPassedOn() {
        when(financials.hasHeld(company.id())).thenReturn(true);

        assertThat(read().statementHeld()).isTrue();
    }

    @Test
    void aCompanyWithoutAnIsinHasNoPrice() {
        company = listed(Industry.GENERAL, List.of());

        CompanyFacts.Facts found = read();

        assertThat(found.price()).isEmpty();
        assertThat(found.possibleMissingAction()).isFalse();
        verifyNoInteractions(prices);
    }

    @Test
    void aStandaloneBadLoanRatioCountsOnlyFromTheDayItWasKnown() {
        company = listed(Industry.BANK, ISINS);
        accepted(Basis.CONSOLIDATED, statement(Y, Basis.CONSOLIDATED, PUBLISHED, Map.of()));
        var scorer = new CompanyScorer(com.financeengine.research.internal.calc.Scorecard.current(),
                new com.financeengine.research.internal.calc.StaleLimits(18, 10), facts);

        for (LocalDate knownFrom : List.of(AS_OF, AS_OF.plusDays(1))) {
            Statement own = statement(Y, Basis.STANDALONE, knownFrom,
                    Map.of(Item.NET_NPA_PERCENT, number("1")));
            accepted(Basis.STANDALONE, own);

            var shown = scorer.assess(company, AS_OF).shown();

            boolean used = !knownFrom.isAfter(AS_OF);
            assertThat(shown.badLoansCompanyAlone()).isEqualTo(used);
            assertThat(shown.badLoansStatementId())
                    .isEqualTo(Optional.of(own.id()).filter(id -> used));
            // it is not one of the years the score was worked out from
            assertThat(shown.statementIds()).doesNotContain(own.id()).hasSize(1);
        }
    }

    /** The general example of RFC 0005, from what filings and marketdata would answer. */
    @Test
    void theStoredExampleScoresAsWorkedByHand() {
        MadeUp.Books books = MadeUp.general();
        Statement[] statements = books.facts().standalone().stream()
                .map(made -> {
                    Map<Item, BigDecimal> rupees = new java.util.EnumMap<>(Item.class);
                    made.figures().values().forEach(
                            (item, value) -> rupees.put(Item.valueOf(item.name()), value));
                    return statement(made.figures().periodEnd(), Basis.STANDALONE,
                            made.knownFrom(), rupees);
                })
                .toArray(Statement[]::new);
        accepted(Basis.STANDALONE, statements);
        when(prices.latest(ISINS, AS_OF))
                .thenReturn(Optional.of(new Price(AS_OF, number("345.60"))));
        when(prices.perShareFactor(any(), any(), any())).thenReturn(Optional.of(BigDecimal.ONE));
        var scorer = new CompanyScorer(com.financeengine.research.internal.calc.Scorecard.current(),
                new com.financeengine.research.internal.calc.StaleLimits(18, 10), facts);

        assertThat(scorer.assess(company, AS_OF).shown().overall()).contains(number("72.38"));
    }
}
