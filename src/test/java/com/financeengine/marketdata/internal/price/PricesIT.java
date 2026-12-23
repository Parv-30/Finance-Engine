package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.ActionNotAllowedException;
import com.financeengine.marketdata.api.ActionNotFoundException;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.PriceFileResult;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class PricesIT {

    private static final String HEADER = "isin,trade_date,close,source\n";
    private static final String OLD = "INE000A01010";
    private static final String NEW = "INE000A01028";
    private static final String URL = "https://example.test/notice";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T05:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @TempDir
    private Path inbox;

    private JdbcPriceAdmin admin;
    private JdbcSharePrices prices;

    @BeforeEach
    void wire() {
        var properties = new PriceProperties(inbox, new BigDecimal("40"), ZoneOffset.UTC);
        var store = new PriceStore(jdbc);
        admin = new JdbcPriceAdmin(store, new TransactionTemplate(transactions), properties, CLOCK,
                new PriceFileReader(List.of(new SimplePriceLayout())));
        prices = new JdbcSharePrices(store, properties, CLOCK);
    }

    @Test
    void importingTwiceStoresEachPriceOnce() throws IOException {
        file("a.csv", OLD + ",2026-12-22,345.60,x\n" + OLD + ",2026-12-23,346,x\nbad line\n");

        PriceFileResult first = admin.importInbox().files().getFirst();
        PriceFileResult second = admin.importInbox().files().getFirst();

        assertThat(first).isEqualTo(new PriceFileResult("a.csv", 2, 0, 1, null));
        assertThat(second).isEqualTo(new PriceFileResult("a.csv", 0, 2, 1, null));
        assertThat(count("price")).isEqualTo(2);
        assertThat(count("price_held")).isEqualTo(1);
    }

    @Test
    void aDifferentValueIsHeldAndTheStoredOneKept() throws IOException {
        file("a.csv", OLD + ",2026-12-23,100,x\n");
        admin.importInbox();
        file("b.csv", OLD + ",2026-12-23,101,x\n");

        List<PriceFileResult> results = admin.importInbox().files();

        assertThat(results.get(1)).isEqualTo(new PriceFileResult("b.csv", 0, 0, 1, null));
        assertThat(prices.latest(List.of(OLD), LocalDate.of(2026, 12, 24)).orElseThrow().close())
                .isEqualByComparingTo("100");
        assertThat(count("price_held")).isEqualTo(1);
    }

    @Test
    void anUnknownHeaderStoresNothingAndAMissingInboxIsEmpty() throws IOException {
        Files.writeString(inbox.resolve("z.csv"), "SYMBOL,CLOSE\nA,1\n");

        assertThat(admin.importInbox().files().getFirst().rejected()).contains("header");
        assertThat(count("price")).isZero();

        Files.delete(inbox.resolve("z.csv"));
        Files.delete(inbox);
        assertThat(admin.importInbox().files()).isEmpty();
    }

    @Test
    void theSeriesJoinsIsinsAndAdjustsForActionsUntilCancelled() throws IOException {
        file("a.csv", OLD + ",2026-12-01,500,x\n" + NEW + ",2026-12-02,101,x\n");
        admin.importInbox();
        CorporateAction split = admin.addAction(split("2"));

        PriceSeries adjusted = series();
        admin.cancelAction(split.id());
        PriceSeries cancelled = series();

        assertThat(adjusted.points()).extracting(PricePoint::adjustedClose)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100"), new BigDecimal("101"));
        assertThat(adjusted.suspectDates()).isEmpty();
        assertThat(cancelled.suspectDates()).containsExactly(LocalDate.of(2026, 12, 2));
        assertThat(prices.perShareFactor(List.of(OLD, NEW), LocalDate.of(2026, 3, 31), LocalDate.of(2026, 12, 2))
                .orElseThrow()).isEqualByComparingTo("1");
    }

    @Test
    void anActionIsAddedOnceAndAContradictionRefused() {
        CorporateAction first = admin.addAction(split("2"));

        assertThat(admin.addAction(split("2.00")).id()).isEqualTo(first.id());
        assertThatThrownBy(() -> admin.addAction(split("5"))).isInstanceOf(ActionNotAllowedException.class);
        assertThat(admin.actions(List.of(OLD, NEW))).hasSize(1);
    }

    @Test
    void cancellingKeepsTheRecordAndAllowsACorrection() {
        long id = admin.addAction(split("5")).id();

        Instant cancelledAt = admin.cancelAction(id).cancelledAt();

        assertThat(admin.cancelAction(id).cancelledAt()).isEqualTo(cancelledAt);
        assertThat(admin.addAction(split("2")).id()).isNotEqualTo(id);
        assertThat(admin.actions(List.of(OLD))).hasSize(2);
        assertThatThrownBy(() -> admin.cancelAction(-1)).isInstanceOf(ActionNotFoundException.class);
    }

    @Test
    void theDatabaseRefusesAPriceThatIsNotAPositiveNumber() {
        for (String value : List.of("0", "-1", "NaN", "Infinity")) {
            assertThatThrownBy(() -> jdbc.sql("""
                    insert into marketdata.price (isin, trade_date, close, file_sha256, line_number, recorded_at)
                    values (?, date '2026-12-01', ?::numeric, 'x', 2, now())
                    """).params(OLD, value).update()).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private NewCorporateAction split(String to) {
        return new NewCorporateAction(OLD, LocalDate.of(2026, 12, 2), ActionKind.SPLIT, new BigDecimal("10"),
                new BigDecimal(to), NEW, null, URL);
    }

    private PriceSeries series() {
        return prices.series(List.of(OLD, NEW), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24));
    }

    private void file(String name, String lines) throws IOException {
        Files.writeString(inbox.resolve(name), HEADER + lines);
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from marketdata." + table).query(Integer.class).single();
    }
}
