package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.HeldPrice;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.PriceFileResult;
import com.financeengine.marketdata.api.Resolution;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class PriceReviewIT {

    private static final String HEADER = "isin,trade_date,close,source\n";
    private static final String ISIN = "INE000A01010";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 23);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T05:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @TempDir
    private Path inbox;

    private JdbcPriceAdmin admin;
    private JdbcSharePrices prices;
    private JdbcPriceReview review;

    @BeforeEach
    void wire() {
        var properties = new PriceProperties(inbox, new BigDecimal("40"), ZoneOffset.UTC);
        var store = new PriceStore(jdbc);
        var transaction = new TransactionTemplate(transactions);
        admin = new JdbcPriceAdmin(store, transaction, properties, CLOCK,
                new PriceFileReader(List.of(new SimplePriceLayout())));
        prices = new JdbcSharePrices(store, properties, CLOCK);
        review = new JdbcPriceReview(store, transaction, CLOCK);
    }

    @Test
    void acceptingReplacesThePriceAndRecordsTheOldOne() throws IOException {
        load("a.csv", "100");
        load("b.csv", "101");
        admin.addAction(new NewCorporateAction(ISIN, DAY.plusDays(1), ActionKind.SPLIT, BigDecimal.TEN,
                new BigDecimal("2"), null, null, "https://example.test/notice"));
        long id = open().getFirst().id();

        review.accept(id);

        assertThat(latest()).isEqualByComparingTo("101");
        assertThat(prices.series(List.of(ISIN), DAY, DAY).points().getFirst().adjustedClose())
                .isEqualByComparingTo("20.2");
        assertThat(changes()).containsExactly("100>101 by " + id);
        assertThat(review.rows(10)).singleElement().satisfies(row -> {
            assertThat(row.resolution()).isEqualTo(Resolution.ACCEPTED);
            assertThat(row.acceptable()).isFalse();
        });
    }

    @Test
    void decidingTwiceChangesNothing() throws IOException {
        load("a.csv", "100");
        load("b.csv", "101");
        long id = open().getFirst().id();
        review.accept(id);

        assertThatThrownBy(() -> review.accept(id)).isInstanceOf(HeldRowNotAllowedException.class);
        assertThatThrownBy(() -> review.reject(id)).isInstanceOf(HeldRowNotAllowedException.class);
        assertThat(changes()).hasSize(1);
        assertThatThrownBy(() -> review.accept(-1)).isInstanceOf(HeldRowNotFoundException.class);
        assertThatThrownBy(() -> review.reject(-1)).isInstanceOf(HeldRowNotFoundException.class);
    }

    @Test
    void aRejectedValueStaysOutOfTheOpenRowsButCanStillBeAccepted() throws IOException {
        load("a.csv", "100");
        load("b.csv", "101");
        long id = open().getFirst().id();
        review.reject(id);

        PriceFileResult again = load("c.csv", "101");

        assertThat(again).isEqualTo(new PriceFileResult("c.csv", 0, 1, 0, null));
        assertThat(open()).isEmpty();
        assertThat(latest()).isEqualByComparingTo("100");
        review.accept(id);
        assertThat(latest()).isEqualByComparingTo("101");
    }

    @Test
    void aRejectedValueIsStoredWhenNoPriceIsStored() throws IOException {
        file("a.csv", line("10") + line("11"));
        admin.importInbox();
        open().forEach(row -> review.reject(row.id()));

        PriceFileResult corrected = load("b.csv", "10");

        assertThat(corrected).isEqualTo(new PriceFileResult("b.csv", 1, 0, 0, null));
        assertThat(latest()).isEqualByComparingTo("10");
    }

    @Test
    void aChangeKeepsWhenTheOldPriceWasRecorded() throws IOException {
        load("a.csv", "100");
        load("b.csv", "101");

        review.accept(open().getFirst().id());

        assertThat(jdbc.sql("select count(*) from marketdata.price_change where old_recorded_at = ?")
                .param(CLOCK.instant().atOffset(ZoneOffset.UTC))
                .query(Integer.class)
                .single()).isEqualTo(1);
    }

    @Test
    void aReplacedValueIsNotHeldOpenAgainAndCanBeBroughtBack() throws IOException {
        load("a.csv", "100");
        load("b.csv", "101");
        review.accept(open().getFirst().id());

        admin.importInbox();

        assertThat(open()).isEmpty();
        assertThat(latest()).isEqualByComparingTo("101");
        HeldPrice old = review.rows(10).stream().filter(HeldPrice::acceptable).findFirst().orElseThrow();
        assertThat(old.fileName()).isEqualTo("a.csv");
        review.accept(old.id());
        assertThat(latest()).isEqualByComparingTo("100");
        assertThat(changes()).hasSize(2);
    }

    @Test
    void acceptingOneLineOfAConflictInAFileStoresItAndRejectsTheOthers() throws IOException {
        file("a.csv", line("10") + line("11"));
        admin.importInbox();
        List<HeldPrice> rows = open();
        assertThat(rows).allMatch(HeldPrice::acceptable);

        review.accept(rows.getFirst().id());

        assertThat(open()).isEmpty();
        assertThat(latest()).isNotNull();
        assertThat(changes()).hasSize(1).first().asString().startsWith("null>");
    }

    @Test
    void aLineWithoutAUsablePriceCanOnlyBeRejected() throws IOException {
        file("a.csv", ISIN + "," + DAY + ",abc,x\n");
        admin.importInbox();
        HeldPrice row = open().getFirst();

        assertThat(row.acceptable()).isFalse();
        assertThatThrownBy(() -> review.accept(row.id())).isInstanceOf(HeldRowNotAllowedException.class);
        review.reject(row.id());
        assertThat(open()).isEmpty();
        assertThat(changes()).isEmpty();
    }

    @Test
    void concurrentDecisionsEachStartFromWhatTheOtherLeft() throws Exception {
        load("a.csv", "100");
        load("b.csv", "101");
        load("c.csv", "102");
        List<HeldPrice> rows = open();

        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> review.accept(rows.get(0).id())),
                CompletableFuture.runAsync(() -> review.accept(rows.get(1).id())))
                .get(20, TimeUnit.SECONDS);

        List<String> changes = changes();
        assertThat(changes).hasSize(2);
        assertThat(changes.get(0)).startsWith("100>");
        String between = changes.get(0).substring(4, 7);
        assertThat(changes.get(1)).startsWith(between + ">");
        assertThat(changes.get(1).substring(4, 7)).isEqualTo(latest().toPlainString());
    }

    private PriceFileResult load(String name, String close) throws IOException {
        file(name, line(close));
        return admin.importInbox().files().stream().filter(file -> file.fileName().equals(name)).findFirst()
                .orElseThrow();
    }

    private static String line(String close) {
        return ISIN + "," + DAY + "," + close + ",x\n";
    }

    private void file(String name, String lines) throws IOException {
        Files.writeString(inbox.resolve(name), HEADER + lines);
    }

    private List<HeldPrice> open() {
        return review.rows(10).stream().filter(row -> row.resolution() == null).toList();
    }

    private BigDecimal latest() {
        return prices.latest(List.of(ISIN), DAY).orElseThrow().close();
    }

    private List<String> changes() {
        return jdbc.sql("""
                select coalesce(old_close::text, 'null') || '>' || new_close::text || ' by ' || held_id
                from marketdata.price_change order by id
                """).query(String.class).list();
    }
}
