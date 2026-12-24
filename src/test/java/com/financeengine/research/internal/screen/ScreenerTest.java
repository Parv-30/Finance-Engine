package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.calc.FigureItem.*;
import static com.financeengine.research.internal.screen.MadeUp.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenReason;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.internal.calc.Metric;
import com.financeengine.research.internal.calc.ScoreComponent;
import com.financeengine.research.internal.calc.Scorecard;
import com.financeengine.research.internal.calc.StaleLimits;
import com.financeengine.research.internal.calc.Warning;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.json.JsonMapper;

class ScreenerTest {

    private static final ScreenRules NO_RULES = new ScreenRules(Set.of(), Map.of(), Set.of(), false);

    private final List<Company> companies = new ArrayList<>();
    private final Map<UUID, Books> books = new HashMap<>();

    private Company add(String name, Industry industry, Books stored) {
        Company company = company(name, industry);
        companies.add(company);
        books.put(company.id(), stored);
        return company;
    }

    private ScreenResult screen(ScreenRules rules) {
        Screener screener = new Screener(Scorecard.current(), new StaleLimits(18, 10),
                (company, asOf) -> books.get(company.id()).facts());
        return screener.screen(companies, rules, AS_OF);
    }

    private static ScreenRules minimum(Component component, String score) {
        return new ScreenRules(Set.of(), Map.of(component, new BigDecimal(score)), Set.of(), false);
    }

    private static ScreenRules excluding(CompanyWarning... warnings) {
        return new ScreenRules(Set.of(), Map.of(), Set.of(warnings), false);
    }

    private static List<String> names(List<ScreenEntry> entries) {
        return entries.stream().map(ScreenEntry::companyName).toList();
    }

    @Test
    void aPassedCompanyShowsItsScoresAndTheStatementsBehindThem() {
        Books stored = general();
        add("Alpha", Industry.GENERAL, stored);

        ScreenResult result = screen(NO_RULES);

        assertThat(result.asOf()).isEqualTo(AS_OF);
        assertThat(result.scorecardVersion()).isEqualTo("2");
        ScreenEntry entry = result.passed().getFirst();
        assertThat(entry.reasons()).isEmpty();
        CompanyScore score = entry.score();
        assertThat(score.overall()).contains(new BigDecimal("72.38"));
        assertThat(score.components()).containsEntry(Component.RISK, new BigDecimal("93.75"));
        assertThat(score.basis()).contains(FiguresBasis.STANDALONE);
        assertThat(score.periodEnd()).contains(Y);
        assertThat(score.statementIds()).containsExactly(stored.id(Y3), stored.id(Y1), stored.id(Y));
        assertThat(score.price().orElseThrow().close()).isEqualByComparingTo("345.60");
        assertThat(score.knownMetrics()).isEqualTo(8);
        assertThat(score.totalMetrics()).isEqualTo(8);
        assertThat(score.metrics()).filteredOn(m -> m.metric() == ScoreMetric.ROE).singleElement()
                .satisfies(m -> assertThat(m.value()).contains(new BigDecimal("20.00")));
    }

    @Test
    void passedCompaniesAreOrderedByOverallScoreThenName() {
        add("Gamma", Industry.GENERAL, general());
        add("Dear", Industry.GENERAL, general());
        books.get(companies.get(1).id()).close = "690";
        add("Beta", Industry.GENERAL, general());

        assertThat(names(screen(NO_RULES).passed())).containsExactly("Beta", "Gamma", "Dear");
    }

    @Test
    void everyRuleThatFailedIsNamed() {
        Books stored = general().set(Y, OPERATING_CASH_FLOW, "-5");
        stored.priceDate = AS_OF.minusDays(11);
        add("Alpha", Industry.GENERAL, stored);
        ScreenRules rules = new ScreenRules(Set.of(Industry.BANK),
                Map.of(Component.QUALITY, new BigDecimal("75.01"),
                        Component.GROWTH, new BigDecimal("65")),
                Set.of(CompanyWarning.PROFIT_WITHOUT_CASH), true);

        ScreenResult result = screen(rules);

        assertThat(result.passed()).isEmpty();
        assertThat(result.notJudged()).isEmpty();
        assertThat(result.failed().getFirst().reasons()).containsExactly(
                ScreenReason.industry(),
                ScreenReason.minimumScore(Component.QUALITY),
                ScreenReason.excludedWarning(CompanyWarning.PROFIT_WITHOUT_CASH),
                ScreenReason.staleData());
    }

    @Test
    void aMissingFigureLeavesACompanyUnjudgedNotZero() {
        add("Alpha", Industry.GENERAL, general().without(Y3, REVENUE));

        ScreenResult result = screen(NO_RULES);

        assertThat(result.passed()).isEmpty();
        assertThat(result.failed()).isEmpty();
        ScreenEntry entry = result.notJudged().getFirst();
        assertThat(entry.reasons()).containsExactly(ScreenReason.scoreUnknown(Component.GROWTH));
        assertThat(entry.score().overall()).isEmpty();
        assertThat(entry.score().components()).doesNotContainKey(Component.GROWTH);
        assertThat(entry.score().knownMetrics()).isEqualTo(7);
    }

    @Test
    void aCompanyWithoutPriceOrFiguresIsNotJudged() {
        Books noPrice = general();
        noPrice.close = null;
        add("No price", Industry.GENERAL, noPrice);
        add("Nothing", Industry.GENERAL, new Books());

        ScreenResult result = screen(minimum(Component.QUALITY, "0"));

        assertThat(names(result.notJudged())).containsExactly("No price", "Nothing");
        assertThat(result.notJudged().getFirst().reasons())
                .containsExactly(ScreenReason.scoreUnknown(Component.VALUATION));
        assertThat(result.notJudged().getLast().reasons()).containsExactly(
                ScreenReason.scoreUnknown(Component.QUALITY),
                ScreenReason.scoreUnknown(Component.GROWTH),
                ScreenReason.scoreUnknown(Component.RISK),
                ScreenReason.scoreUnknown(Component.VALUATION));
    }

    @Test
    void aRuleThatCertainlyFailsDecidesEvenWithAGapElsewhere() {
        add("Alpha", Industry.GENERAL, general().without(Y3, REVENUE));

        ScreenResult result = screen(minimum(Component.QUALITY, "80"));

        assertThat(result.notJudged()).isEmpty();
        assertThat(result.failed().getFirst().reasons())
                .containsExactly(ScreenReason.minimumScore(Component.QUALITY));
    }

    @Test
    void anInsurerIsNeverJudged() {
        add("Cover", Industry.INSURER, general());

        ScreenResult result = screen(new ScreenRules(Set.of(Industry.GENERAL), Map.of(),
                Set.of(), false));

        assertThat(result.notJudged().getFirst().reasons()).containsExactly(ScreenReason.insurer());
    }

    @Test
    void onlyListedCompaniesAreScreened() {
        for (ListingStatus status : ListingStatus.values()) {
            UUID id = UUID.randomUUID();
            companies.add(new Company(id, status.name(), Industry.GENERAL, status, List.of()));
            books.put(id, general());
        }

        assertThat(names(screen(NO_RULES).passed())).containsExactly("LISTED");
    }

    @Test
    void anExcludedWarningThatCannotBeToldLeavesACompanyUnjudged() {
        add("Alpha", Industry.GENERAL,
                general().without(Y, OPERATING_CASH_FLOW).without(Y1, REVENUE));

        ScreenResult result = screen(excluding(CompanyWarning.REVENUE_DOWN,
                CompanyWarning.PROFIT_WITHOUT_CASH));

        assertThat(result.notJudged().getFirst().reasons()).containsExactly(
                ScreenReason.warningUnknown(CompanyWarning.REVENUE_DOWN),
                ScreenReason.warningUnknown(CompanyWarning.PROFIT_WITHOUT_CASH));
        assertThat(screen(NO_RULES).passed()).hasSize(1);
    }

    @Test
    void aLossNeedsNoCashFlowToRuleOutProfitWithoutCash() {
        add("Alpha", Industry.GENERAL,
                general().set(Y, PROFIT_AFTER_TAX, "-10").without(Y, OPERATING_CASH_FLOW));

        ScreenResult result = screen(excluding(CompanyWarning.PROFIT_WITHOUT_CASH));

        assertThat(result.notJudged()).isEmpty();
        assertThat(result.passed()).hasSize(1);
    }

    @Test
    void whatWasNotYetKnownOrTradedIsNotUsed() {
        Books stored = general().knownFrom(Y, AS_OF.plusDays(1));
        stored.priceDate = AS_OF.plusDays(1);
        add("Alpha", Industry.GENERAL, stored);

        CompanyScore score = screen(NO_RULES).notJudged().getFirst().score();

        assertThat(score.periodEnd()).contains(Y1);
        assertThat(score.statementIds()).containsExactly(stored.id(Y3), stored.id(Y1));
        assertThat(score.price()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(names = {"BANK", "NBFC"})
    void aLenderNeedsNoCashFlowToBeClearOfProfitWithoutCash(Industry industry) {
        add("Alpha", industry, general().without(Y, OPERATING_CASH_FLOW));

        ScreenResult result = screen(excluding(CompanyWarning.PROFIT_WITHOUT_CASH));

        assertThat(result.notJudged().getFirst().reasons())
                .doesNotContain(ScreenReason.warningUnknown(CompanyWarning.PROFIT_WITHOUT_CASH));
    }

    @Test
    void aLenderScoredWithoutCapitalAdequacyCarriesTheNote() {
        add("Alpha", Industry.BANK, general().set(Y, NET_NPA_PERCENT, "1"));

        CompanyScore score = screen(NO_RULES).notJudged().getFirst().score();

        assertThat(score.components()).containsKey(Component.RISK);
        assertThat(score.capitalNotIncluded()).isTrue();
    }

    @Test
    void aScoreStoredBeforeTheCapitalNoteStillReads() {
        String stored = "{\"industry\":\"GENERAL\",\"statementIds\":[],\"metrics\":[],"
                + "\"components\":{},\"knownMetrics\":0,\"totalMetrics\":0,\"warnings\":[],"
                + "\"staleFigures\":false,\"stalePrice\":false}";

        CompanyScore score = JsonMapper.builder().build().readValue(stored, CompanyScore.class);

        assertThat(score.capitalNotIncluded()).isFalse();
        assertThat(score.badLoansCompanyAlone()).isFalse();
        assertThat(score.badLoansStatementId()).isEmpty();
    }

    @Test
    void theApiNamesMatchThoseOfTheCalculation() {
        assertThat(names(ScoreMetric.values())).isEqualTo(names(Metric.values()));
        assertThat(names(Component.values())).isEqualTo(names(ScoreComponent.values()));
        assertThat(names(CompanyWarning.values())).isEqualTo(names(Warning.values()));
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
