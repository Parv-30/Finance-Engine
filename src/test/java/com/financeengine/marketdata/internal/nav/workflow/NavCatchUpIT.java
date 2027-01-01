package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The history steps against the real tables, with a source in memory and a fixed clock. */
@DatabaseTest
class NavCatchUpIT {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    // Already 23 December in India, still the 22nd in UTC.
    private static final Instant NOW = Instant.parse("2026-12-22T20:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    private final FakeNavSource source = new FakeNavSource();
    private NavCoverage coverage;
    private List<StepDefinition> steps;

    @BeforeEach
    void wire() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        URI unused = URI.create("http://127.0.0.1:1/unused");
        var properties = new NavProperties(unused, unused, true, false, INDIA, Path.of("unused"), 1000, 1,
                new BigDecimal("5"), 7, 31, true, Duration.ofMinutes(2),
                new BigDecimal("25"), 30);
        var loader = new NavLoader(jdbc, clock, INDIA, new NavChecks(1, new BigDecimal("5")));
        coverage = new NavCoverage(JdbcClient.create(jdbc));
        steps = new NavCollectionWorkflow(source, loader, coverage, clock, properties).definition().steps();
    }

    @Test
    void theFirstRunAsksForTheLastSevenDays() throws Exception {
        collectHistory();

        assertThat(source.ranges).containsExactly(new FakeNavSource.Range(TODAY.minusDays(7), TODAY));
        assertThat(coverage.coveredThrough()).contains(TODAY);
        assertThat(fullFrom()).isEqualTo(TODAY.minusDays(7));
        assertThat(jdbc.queryForObject("select files_from from marketdata.nav_coverage", LocalDate.class))
                .isEqualTo(TODAY.minusDays(7));
    }

    @Test
    void afterALongGapSuccessiveRunsLeaveNoDateOut() throws Exception {
        LocalDate lastCovered = TODAY.minusDays(100);
        transaction.executeWithoutResult(status -> coverage.advance(lastCovered, lastCovered));

        for (int run = 0; run < 10 && coverage.coveredThrough().orElseThrow().isBefore(TODAY); run++) {
            collectHistory();
        }

        assertThat(coverage.coveredThrough()).contains(TODAY);
        // Later ranges follow on, so the start of what is complete stays where it was.
        assertThat(fullFrom()).isEqualTo(lastCovered);
        assertThat(source.ranges).hasSizeGreaterThan(1).allSatisfy(range -> {
            assertThat(range.to()).isBeforeOrEqualTo(TODAY);
            assertThat(range.from().datesUntil(range.to().plusDays(1)).count()).isBetween(1L, 31L);
        });
        List<LocalDate> stored = jdbc.queryForList(
                "select nav_date from marketdata.nav order by nav_date", LocalDate.class);
        assertThat(stored).containsExactlyElementsOf(
                lastCovered.minusDays(7).datesUntil(TODAY.plusDays(1)).toList());
    }

    @Test
    void coverageNeverMovesBack() {
        transaction.executeWithoutResult(status -> coverage.advance(TODAY.minusDays(7), TODAY));
        transaction.executeWithoutResult(
                status -> coverage.advance(TODAY.minusDays(30), TODAY.minusDays(1)));

        assertThat(coverage.coveredThrough()).contains(TODAY);
        assertThat(fullFrom()).isEqualTo(TODAY.minusDays(7));
    }

    @Test
    void theHistoryFetchPassesOnWhereItsRangeStarts() throws Exception {
        assertThat(execute(2, "{}").outputJson())
                .contains("\"coversFrom\":\"2026-12-16\"", "\"coversThrough\":\"2026-12-23\"");
    }

    // A run can be between its two history steps while the application is replaced.
    @Test
    void aFetchFromBeforeTheRangeStartWasPassedOnClaimsOnlyItsLastDate() throws Exception {
        StepResult fetched = execute(2, "{}");
        String old = fetched.outputJson().replace("\"coversFrom\":\"2026-12-16\",", "");
        assertThat(old).doesNotContain("coversFrom");

        StepResult loaded = execute(3, old);
        transaction.executeWithoutResult(status -> loaded.writes().run());

        assertThat(fullFrom()).isEqualTo(TODAY);
        assertThat(coverage.coveredThrough()).contains(TODAY);
    }

    private LocalDate fullFrom() {
        return jdbc.queryForObject("select full_from from marketdata.nav_coverage", LocalDate.class);
    }

    // Each load is applied as the engine would: its writes in one transaction.
    private void collectHistory() throws Exception {
        StepResult fetched = execute(2, "{}");
        StepResult loaded = execute(3, fetched.outputJson());
        transaction.executeWithoutResult(status -> loaded.writes().run());
    }

    private StepResult execute(int step, String input) throws Exception {
        return steps.get(step).handler().execute(
                new StepContext(UUID.randomUUID(), steps.get(step).name(), 1, "key", input));
    }
}
