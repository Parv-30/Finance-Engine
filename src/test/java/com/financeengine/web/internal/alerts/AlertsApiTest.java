package com.financeengine.web.internal.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.financeengine.engine.api.DeadDeliveries;
import com.financeengine.engine.api.DeadDelivery;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.engine.api.WorkflowSummary;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.HeldPrice;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.HeldRow;
import com.financeengine.marketdata.api.NavFreshness;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.portfolio.api.FundFall;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioAlerts;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.portfolio.api.StuckPurchase;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ShareFall;
import com.financeengine.research.api.ShortlistAlerts;
import com.financeengine.research.api.ShortlistSummary;
import com.financeengine.research.api.Shortlists;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The alerts request against stand-ins. Made-up values; today is 2026-12-31. */
class AlertsApiTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final BigDecimal TEN = new BigDecimal("10");
    private static final BigDecimal TWENTY = new BigDecimal("20");

    @SuppressWarnings("unchecked")
    private final ObjectProvider<Repairs> repairsProvider = mock(ObjectProvider.class);
    private final Repairs repairs = mock(Repairs.class);
    private final EngineRuns runs = mock(EngineRuns.class);
    private final DeadDeliveries deliveries = mock(DeadDeliveries.class);
    private final NavFreshness freshness = mock(NavFreshness.class);
    private final HeldReview heldNavs = mock(HeldReview.class);
    private final StatementReview statements = mock(StatementReview.class);
    private final PriceReview heldPrices = mock(PriceReview.class);
    private final PortfolioAlerts portfolioAlerts = mock(PortfolioAlerts.class);
    private final Portfolio portfolio = mock(Portfolio.class);
    private final ShortlistAlerts shortlistAlerts = mock(ShortlistAlerts.class);
    private final Shortlists shortlists = mock(Shortlists.class);
    private final Companies companies = mock(Companies.class);
    private final SharePrices sharePrices = mock(SharePrices.class);
    private final NavStatus navStatus = mock(NavStatus.class);
    private final NavHistory navs = mock(NavHistory.class);

    @BeforeEach
    void nothingIsWrong() {
        when(repairsProvider.getObject()).thenReturn(repairs);
        when(portfolio.summary()).thenReturn(new PortfolioSummary(List.of(), null));
        newestNav(Optional.of(date("2026-12-30")));
    }

    @Test
    void nothingWrongGivesNoAlerts() throws Exception {
        assertThat(alerts()).isEqualTo("[]");
    }

    @Test
    void aProposedRepairWaits() throws Exception {
        when(repairs.repairs(anyInt())).thenReturn(List.of(repair(RepairStatus.PROPOSED),
                repair(RepairStatus.APPLIED)));

        assertThat(alerts()).isEqualTo("[{\"kind\":\"REPAIR_WAITING\",\"severity\":\"ACT\","
                + "\"title\":\"1 repair is waiting for your decision\","
                + "\"whatToDo\":\"Open the Engine page, read what would change, then approve or reject it.\","
                + "\"href\":\"#/engine\",\"asOf\":\"2026-12-30\"}]");
    }

    @Test
    void aFailedRunShowsUntilALaterOneSucceeds() throws Exception {
        workflow("made-up.job", run(RunStatus.FAILED, "2026-12-30T01:00:00Z"),
                run(RunStatus.SUCCEEDED, "2026-12-29T01:00:00Z"));
        assertThat(alerts()).contains("\"kind\":\"RUN_FAILED\"", "A background job failed: another job",
                "\"asOf\":\"2026-12-30\"").doesNotContain("made-up.job");

        workflow("made-up.job", run(RunStatus.FAILED, "2026-12-30T01:00:00Z"),
                run(RunStatus.SUCCEEDED, "2026-12-31T01:00:00Z"));
        assertThat(alerts()).isEqualTo("[]");
    }

    @Test
    void aFailedRunThatNeverSucceededShows() throws Exception {
        workflow("made-up.job", run(RunStatus.FAILED, "2026-12-30T01:00:00Z"), null);

        assertThat(alerts()).contains("\"kind\":\"RUN_FAILED\"");
    }

    @ParameterizedTest
    @CsvSource({"marketdata.nav-collection, daily price download",
            "marketdata.nav-backfill, price history download", "marketdata.nav-reload, price reload",
            "filings.collect-site, company website check", "filings.read-pdf, report reading",
            "filings.risk-notes, risk notes", "research.explain, company explanation",
            "engine.repair, repair check"})
    void aFailedJobIsNamedInPlainWords(String workflow, String name) throws Exception {
        workflow(workflow, run(RunStatus.FAILED, "2026-12-30T01:00:00Z"), null);

        assertThat(alerts()).contains("\"title\":\"A background job failed: " + name + "\"")
                .doesNotContain(workflow);
    }

    @Test
    void aDeadDeliveryShows() throws Exception {
        when(deliveries.dead(anyInt())).thenReturn(List.of(mock(DeadDelivery.class)));

        assertThat(alerts()).contains("\"kind\":\"DELIVERY_FAILED\"");
    }

    @Test
    void oldNavsShow() throws Exception {
        when(freshness.newerThan(4)).thenReturn(Optional.of(date("2026-12-20")));

        assertThat(alerts()).contains("\"kind\":\"NAVS_OLD\"", "\"asOf\":\"2026-12-20\"");
    }

    @Test
    void openHeldRowsShowAndDecidedOnesDoNot() throws Exception {
        when(heldNavs.rows(anyInt())).thenReturn(List.of(navRow(null), navRow(Resolution.REJECTED)));
        when(statements.held(anyInt())).thenReturn(List.of(mock(StatementRecord.class)));
        when(heldPrices.rows(anyInt())).thenReturn(List.of(priceRow(Resolution.REJECTED)));

        assertThat(alerts()).contains("1 fund price row is waiting for your review",
                "1 company result is waiting for your review").doesNotContain("share price row");
    }

    @Test
    void stuckPurchasesAndFallsAreWordedPlainly() throws Exception {
        when(portfolioAlerts.stuck(10)).thenReturn(List.of(new StuckPurchase(UUID.randomUUID(), 101,
                "Made-up Fund", date("2026-12-01"), new BigDecimal("5000.00"), StuckPurchase.Why.UNEXPLAINED)));
        when(portfolioAlerts.falls(TEN, 90)).thenReturn(List.of(new FundFall(101, "Made-up Fund",
                new BigDecimal("125.00"), date("2026-11-10"), new BigDecimal("110.00"), date("2026-12-30"),
                new BigDecimal("12.00"))));
        when(shortlistAlerts.falls(TWENTY, 90)).thenReturn(List.of(new ShareFall(COMPANY, "Alpha",
                new BigDecimal("400.00"), date("2026-10-05"), new BigDecimal("300.00"), date("2026-12-30"),
                new BigDecimal("25.00"))));

        assertThat(alerts())
                .contains("A SIP purchase in Made-up Fund is still waiting",
                        "The purchase of Rs 5000.00 dated 2026-12-01 has no units yet.",
                        "Check with your bank that it was paid")
                .contains("Made-up Fund is 12.00% below its recent high",
                        "It was 125.00 on 2026-11-10 and 110.00 on 2026-12-30.",
                        "not a signal to sell", "\"severity\":\"KNOW\"")
                .contains("Alpha is 25.00% below its recent high",
                        "\"href\":\"#/companies/" + COMPANY + "\"");
    }

    @Test
    void aPurchaseWithoutPastPricesNeverSuggestsThatThePaymentFailed() throws Exception {
        stuckBecause(StuckPurchase.Why.HISTORY_NOT_LOADED);

        assertThat(alerts())
                .contains("price history has not been loaded", "Load past prices", "Do not mark it as failed")
                .doesNotContain("your bank", "or mark it as failed");
    }

    @Test
    void aPurchaseWhosePriceIsNotCertainDoesNotSuggestThatThePaymentFailed() throws Exception {
        stuckBecause(StuckPurchase.Why.PRICE_NOT_CERTAIN);

        assertThat(alerts()).contains("is not stored, or is not certain", "Do not mark it as failed")
                .doesNotContain("your bank", "or mark it as failed");
    }

    private void stuckBecause(StuckPurchase.Why why) {
        when(portfolioAlerts.stuck(10)).thenReturn(List.of(new StuckPurchase(UUID.randomUUID(), 101,
                "Made-up Fund", date("2026-12-01"), new BigDecimal("5000.00"), why)));
    }

    @Test
    void anEmptyPriceTableIsNotPassedAsFine() throws Exception {
        newestNav(Optional.empty());

        assertThat(alerts()).contains("\"kind\":\"NOT_CHECKED\"", "No fund prices are stored yet");
    }

    @Test
    void aHeldFundIsCheckedOnlyIfItsPricesCoverTheDays() throws Exception {
        holds("50");
        navs(everyWeek("2026-10-05", "2026-12-28"));
        assertThat(alerts()).isEqualTo("[]");

        String unchecked = "Falls could not be checked for 1 of your funds";
        navs(List.of());
        assertThat(alerts()).contains("\"kind\":\"NOT_CHECKED\"", unchecked);
        // starts too late
        navs(everyWeek("2026-10-12", "2026-12-28"));
        assertThat(alerts()).contains(unchecked);
        // ends too early
        navs(everyWeek("2026-10-05", "2026-12-21"));
        assertThat(alerts()).contains(unchecked);
        // a hole in the middle
        navs(with(everyWeek("2026-10-05", "2026-10-26"), everyWeek("2026-11-09", "2026-12-28")));
        assertThat(alerts()).contains(unchecked);
    }

    @Test
    void aFundNoLongerHeldNeedsNoPrices() throws Exception {
        holds("0");
        navs(List.of());

        assertThat(alerts()).isEqualTo("[]");
    }

    @Test
    void aShortlistedShareIsCheckedOnlyIfItsClosesCoverTheDays() throws Exception {
        shortlisted();
        closes(covering(), List.of(), List.of());
        assertThat(alerts()).isEqualTo("[]");

        String unchecked = "Falls could not be checked for Alpha";
        closes(List.of(), List.of(), List.of());
        assertThat(alerts()).contains("\"kind\":\"NOT_CHECKED\"", unchecked,
                "\"href\":\"#/companies/" + COMPANY + "\"");
        // one recent close says nothing about the 90 days
        closes(List.of(point("2026-12-30", "100")), List.of(), List.of());
        assertThat(alerts()).contains(unchecked);
        closes(shares("2026-10-12", "2026-12-28"), List.of(), List.of());
        assertThat(alerts()).contains(unchecked);
        closes(shares("2026-10-05", "2026-12-14"), List.of(), List.of());
        assertThat(alerts()).contains(unchecked);
        var holed = new ArrayList<>(shares("2026-10-05", "2026-10-26"));
        holed.addAll(shares("2026-11-09", "2026-12-28"));
        closes(holed, List.of(), List.of());
        assertThat(alerts()).contains(unchecked);
        var unadjusted = new ArrayList<>(covering());
        unadjusted.add(point("2026-12-30", null));
        closes(unadjusted, List.of(), List.of());
        assertThat(alerts()).contains(unchecked);
        closes(covering(), List.of(date("2026-12-10")), List.of());
        assertThat(alerts()).contains(unchecked);
    }

    @Test
    void aSharpMoveThatMayBeAnUnrecordedActionAsksForItToBeRecorded() throws Exception {
        shortlisted();
        closes(covering(), List.of(), List.of(date("2026-11-02")));

        assertThat(alerts()).contains("\"kind\":\"NOT_CHECKED\"", "Falls could not be checked for Alpha",
                "2026-11-02", "split, bonus or consolidation", "record it on the company's page")
                .doesNotContain("%", "SHARE_FELL");
    }

    @Test
    void aFailingPartIsSaidAndDoesNotHideTheOthers() throws Exception {
        when(repairsProvider.getObject()).thenThrow(new NoSuchBeanDefinitionException(Repairs.class));
        when(portfolioAlerts.falls(TEN, 90)).thenThrow(new IllegalStateException("secret 7391"));
        when(freshness.newerThan(4)).thenReturn(Optional.of(date("2026-12-20")));

        assertThat(alerts()).contains("Could not check for repairs waiting for you",
                "Could not check your funds for falls", "\"kind\":\"NAVS_OLD\"").doesNotContain("7391");
    }

    @Test
    void everyPartFailingSaysSoForEach() throws Exception {
        var failure = new IllegalStateException("down");
        when(repairsProvider.getObject()).thenThrow(failure);
        when(runs.workflows()).thenThrow(failure);
        when(deliveries.dead(anyInt())).thenThrow(failure);
        when(freshness.newerThan(anyInt())).thenThrow(failure);
        when(heldNavs.rows(anyInt())).thenThrow(failure);
        when(statements.held(anyInt())).thenThrow(failure);
        when(heldPrices.rows(anyInt())).thenThrow(failure);
        when(portfolioAlerts.stuck(anyInt())).thenThrow(failure);
        when(portfolioAlerts.falls(any(), anyInt())).thenThrow(failure);
        when(portfolio.summary()).thenThrow(failure);
        when(shortlistAlerts.falls(any(), anyInt())).thenThrow(failure);
        when(shortlists.shortlists(anyInt())).thenThrow(failure);

        assertThat(alerts().split("\"kind\":\"NOT_CHECKED\"", -1)).hasSize(13);
    }

    private String alerts() throws Exception {
        var properties = new AlertProperties(TEN, TWENTY, 90, 4, 10);
        var controller = new AlertsController(properties,
                Clock.fixed(Instant.parse("2026-12-31T06:00:00Z"), ZoneOffset.UTC), "Asia/Kolkata", 10,
                repairsProvider, runs, deliveries, freshness, heldNavs, statements, heldPrices,
                portfolioAlerts, portfolio, shortlistAlerts, shortlists, companies, sharePrices, navStatus, navs);
        var response = MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/api/v1/alerts")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return response.getContentAsString();
    }

    private void workflow(String name, RunSummary failed, RunSummary succeeded) {
        when(runs.workflows()).thenReturn(List.of(new WorkflowSummary(name, 1, Optional.empty(), Optional.empty())));
        when(runs.runs(new RunQuery(Optional.of(name), Optional.of(RunStatus.FAILED), 1)))
                .thenReturn(List.of(failed));
        when(runs.runs(new RunQuery(Optional.of(name), Optional.of(RunStatus.SUCCEEDED), 1)))
                .thenReturn(succeeded == null ? new ArrayList<>() : List.of(succeeded));
    }

    private static RunSummary run(RunStatus status, String createdAt) {
        Instant at = Instant.parse(createdAt);
        return new RunSummary(UUID.randomUUID(), "made-up.job", 1, "key", status, "trace", at, at);
    }

    private static Repair repair(RepairStatus status) {
        return new Repair(UUID.randomUUID(), UUID.randomUUID(), "w", "s", status, null, null, null,
                Instant.parse("2026-12-30T06:00:00Z"), null);
    }

    private static HeldRow navRow(Resolution resolution) {
        return new HeldRow(1, "r", "sha", 1, "line", Instant.EPOCH, resolution, false);
    }

    private static HeldPrice priceRow(Resolution resolution) {
        return new HeldPrice(1, "r", "sha", "f", 1, "line", Instant.EPOCH, resolution, false);
    }

    private static FundSummary fund(String units, String navDate) {
        return new FundSummary(101, new BigDecimal(units), navDate == null ? null : date(navDate), null, List.of());
    }

    @ParameterizedTest
    // 1:2 and 1:4 bonuses, then a 1:5 bonus with a small real fall; nothing recorded, nothing suspect
    @CsvSource({"600, 400, 400", "500, 400, 400", "600, 500, 470"})
    void aSharpDropWithNoRecordedActionAsksAboutItAndGivesNoFigure(String before, String after, String latest)
            throws Exception {
        shortlisted();
        var points = new ArrayList<>(closesAt("2026-10-05", "2026-11-23", before));
        points.addAll(closesAt("2026-11-30", "2026-12-21", after));
        points.addAll(closesAt("2026-12-28", "2026-12-28", latest));
        closes(points, List.of(), List.of());

        assertThat(alerts()).contains("\"kind\":\"NOT_CHECKED\"", "Falls could not be checked for Alpha",
                "dropped sharply on 2026-11-30", "bonus, split or demerger").doesNotContain("%", "SHARE_FELL");
    }

    @Test
    void aGradualFallRaisesNoQuestion() throws Exception {
        shortlisted();
        var points = new ArrayList<>(closesAt("2026-10-05", "2026-11-23", "600"));
        points.addAll(closesAt("2026-11-30", "2026-12-07", "540"));
        points.addAll(closesAt("2026-12-14", "2026-12-28", "480"));
        closes(points, List.of(), List.of());

        assertThat(alerts()).isEqualTo("[]");
    }

    private static List<PricePoint> closesAt(String from, String to, String close) {
        return shares(from, to).stream()
                .map(point -> new PricePoint(point.date(), new BigDecimal(close), new BigDecimal(close)))
                .toList();
    }

    private void shortlisted() {
        SavedShortlist saved = mock(SavedShortlist.class);
        ScreenResult result = mock(ScreenResult.class);
        UUID id = UUID.randomUUID();
        when(shortlists.shortlists(1)).thenReturn(
                List.of(new ShortlistSummary(id, "June", date("2026-06-30"), "v1", Instant.EPOCH)));
        when(shortlists.shortlist(id)).thenReturn(Optional.of(saved));
        when(saved.result()).thenReturn(result);
        when(result.passed()).thenReturn(List.of(new ScreenEntry(COMPANY, "Alpha", List.of(), null)));
        when(companies.company(COMPANY))
                .thenReturn(Optional.of(new Company(COMPANY, "Alpha", null, null, List.of("X"))));
    }

    private void closes(List<PricePoint> points, List<LocalDate> breaks, List<LocalDate> suspect) {
        when(sharePrices.series(List.of("X"), date("2026-10-02"), date("2026-12-31")))
                .thenReturn(new PriceSeries(points, breaks, suspect));
    }

    private static List<PricePoint> covering() {
        return shares("2026-10-05", "2026-12-28");
    }

    private static List<PricePoint> shares(String from, String to) {
        return date(from).datesUntil(date(to).plusDays(1), Period.ofWeeks(1))
                .map(day -> point(day.toString(), "100"))
                .toList();
    }

    private static List<NavPoint> everyWeek(String from, String to) {
        return date(from).datesUntil(date(to).plusDays(1), Period.ofWeeks(1))
                .map(day -> new NavPoint(day, TEN))
                .toList();
    }

    private static List<NavPoint> with(List<NavPoint> first, List<NavPoint> then) {
        var all = new ArrayList<>(first);
        all.addAll(then);
        return all;
    }

    private void holds(String units) {
        when(portfolio.summary()).thenReturn(new PortfolioSummary(
                List.of(new FundSummary(101, new BigDecimal(units), null, null, List.of())), null));
    }

    private void navs(List<NavPoint> series) {
        when(navs.series(101, date("2026-10-02"), date("2026-12-31"))).thenReturn(series);
    }

    private void newestNav(Optional<LocalDate> newest) {
        when(navStatus.summary()).thenReturn(new NavSummary(Optional.empty(), newest, 0, 0, 0));
    }

    private static PricePoint point(String date, String adjusted) {
        return new PricePoint(date(date), new BigDecimal("100"),
                adjusted == null ? null : new BigDecimal(adjusted));
    }

    private static LocalDate date(String text) {
        return LocalDate.parse(text);
    }
}
