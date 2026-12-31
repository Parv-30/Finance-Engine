package com.financeengine.research.internal.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ShareFall;
import com.financeengine.research.api.ShortlistSummary;
import com.financeengine.research.api.Shortlists;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Made-up companies and closes; today is 2026-12-31. */
class StoredShortlistAlertsTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final UUID LIST = UUID.randomUUID();
    private static final List<String> ISINS = List.of("INF000000AA1");
    private static final BigDecimal TWENTY = new BigDecimal("20");

    private final Shortlists shortlists = mock(Shortlists.class);
    private final Companies companies = mock(Companies.class);
    private final SharePrices prices = mock(SharePrices.class);

    private final StoredShortlistAlerts alerts = new StoredShortlistAlerts(shortlists, companies, prices,
            Clock.fixed(Instant.parse("2026-12-31T06:00:00Z"), ZoneOffset.UTC), ZoneId.of("Asia/Kolkata"));

    @BeforeEach
    void setUp() {
        SavedShortlist saved = mock(SavedShortlist.class);
        ScreenResult result = mock(ScreenResult.class);
        ScreenEntry entry = new ScreenEntry(COMPANY, "Alpha", List.of(), null);
        when(shortlists.shortlists(1)).thenReturn(
                List.of(new ShortlistSummary(LIST, "June", date("2026-06-30"), "v1", Instant.EPOCH)));
        when(shortlists.shortlist(LIST)).thenReturn(Optional.of(saved));
        when(saved.result()).thenReturn(result);
        when(result.passed()).thenReturn(List.of(entry));
        when(companies.company(COMPANY))
                .thenReturn(Optional.of(new Company(COMPANY, "Alpha", null, null, ISINS)));
    }

    private void closes(PricePoint... points) {
        when(prices.series(ISINS, date("2026-10-02"), date("2026-12-31")))
                .thenReturn(new PriceSeries(List.of(points), List.of(), List.of()));
    }

    @Test
    void aFallIsMeasuredOnAdjustedCloses() {
        closes(point("2026-10-05", "400", "400"), point("2026-11-02", "360", "360"),
                point("2026-12-01", "330", "330"), point("2026-12-30", "300", "300"));

        // (400 - 300) / 400 = 0.25
        assertThat(alerts.falls(TWENTY, 90)).containsExactly(new ShareFall(COMPANY, "Alpha",
                new BigDecimal("400.00"), date("2026-10-05"), new BigDecimal("300.00"), date("2026-12-30"),
                new BigDecimal("25.00")));
    }

    @Test
    void aSplitIsNotReadAsAFall() {
        // a one for five split: the close went from 1000 to 200, the value of a holding did not
        closes(point("2026-11-02", "1000", "200"), point("2026-12-30", "198", "198"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void exactlyThePercentCountsAndAShadeLessDoesNot() {
        closes(point("2026-11-02", "500", "500"), point("2026-12-01", "450", "450"),
                point("2026-12-30", "400", "400"));
        assertThat(alerts.falls(TWENTY, 90)).hasSize(1);

        closes(point("2026-11-02", "500", "500"), point("2026-12-01", "450", "450"),
                point("2026-12-30", "400.01", "400.01"));
        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void anUnrecordedBonusGivesNoPercentage() {
        // a one for one bonus nobody recorded: the close halves and reads as a 50 percent fall
        suspect("2026-11-02", point("2026-10-05", "1000", "1000"), point("2026-11-02", "500", "500"),
                point("2026-12-30", "490", "490"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void anUnrecordedConsolidationGivesNoPercentage() {
        // ten shares became one: the jump would pass for the high that the price then fell from
        suspect("2026-11-02", point("2026-10-05", "10", "10"), point("2026-11-02", "100", "100"),
                point("2026-12-30", "70", "70"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    private void suspect(String date, PricePoint... points) {
        when(prices.series(ISINS, date("2026-10-02"), date("2026-12-31")))
                .thenReturn(new PriceSeries(List.of(points), List.of(), List.of(date(date))));
    }

    @Test
    void anUnrecordedOneForTwoBonusIsNotStatedAsAFall() {
        // 600 becomes 400: down 33 percent, under the jump limit
        closes(raw("2026-12-01", "598"), raw("2026-12-02", "600"), raw("2026-12-03", "400"),
                raw("2026-12-04", "402"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void anUnrecordedOneForFourBonusIsNotStatedAsAFall() {
        // 500 becomes 400: down exactly the 20 percent that would raise an alert
        closes(raw("2026-12-01", "498"), raw("2026-12-02", "500"), raw("2026-12-03", "400"),
                raw("2026-12-04", "399"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void anUnrecordedOneForFiveBonusWithASmallRealFallIsNotStatedAsAFall() {
        // 600 becomes 500 by the bonus alone, then really falls to 470: it would read as 22 percent
        closes(raw("2026-12-01", "600"), raw("2026-12-02", "500"), raw("2026-12-03", "485"),
                raw("2026-12-04", "470"));

        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void aSharpDropBeforeTheHighDoesNotHideAFallFromIt() {
        closes(raw("2026-11-02", "600"), raw("2026-11-03", "500"), raw("2026-11-04", "560"),
                raw("2026-11-05", "620"), raw("2026-12-01", "550"), raw("2026-12-30", "490"));

        assertThat(alerts.falls(TWENTY, 90)).singleElement()
                .satisfies(fall -> assertThat(fall.percent()).isEqualByComparingTo("20.97"));
    }

    private static PricePoint raw(String date, String close) {
        return point(date, close, close);
    }

    @Test
    void closesThatCannotBeAdjustedAreNotCompared() {
        // before an action with an unknown effect
        closes(point("2026-11-02", "900", null), point("2026-12-01", "100", "100"),
                point("2026-12-30", "90", "90"));
        assertThat(alerts.falls(TWENTY, 90)).isEmpty();

        // the latest itself cannot be adjusted, so an older close is not passed off as the latest
        closes(point("2026-11-02", "500", "500"), point("2026-12-01", "100", "100"),
                point("2026-12-30", "90", null));
        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    @Test
    void thereIsNothingToSayWithoutPricesOrAShortlist() {
        closes();
        assertThat(alerts.falls(TWENTY, 90)).isEmpty();

        when(shortlists.shortlists(1)).thenReturn(List.of());
        assertThat(alerts.falls(TWENTY, 90)).isEmpty();
    }

    private static PricePoint point(String date, String close, String adjusted) {
        return new PricePoint(date(date), new BigDecimal(close),
                adjusted == null ? null : new BigDecimal(adjusted));
    }

    private static LocalDate date(String text) {
        return LocalDate.parse(text);
    }
}
