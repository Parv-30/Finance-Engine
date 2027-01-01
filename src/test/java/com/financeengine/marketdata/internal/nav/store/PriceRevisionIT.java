package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The price revision moves with every change to stored prices or fund details, and only then. */
@DatabaseTest
class PriceRevisionIT {

    private static final String HISTORY_HEADER = "Scheme Code;Scheme Name;Plan;Option;"
            + "ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;Net Asset Value;Date";
    private static final String LATEST_HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private HeldReview review;

    @Autowired
    private FundCatalogue catalogue;

    private NavLoader loader;

    @BeforeEach
    void wire() {
        loader = new NavLoader(jdbc, CLOCK, ZoneId.of("Asia/Kolkata"), new NavChecks(1, new BigDecimal("100")));
    }

    @Test
    void aLoadMovesItOnceHoweverManyRowsAndNotAtAllWhenNothingChanges() {
        long before = catalogue.priceRevision();
        String file = history("900001;10;18-Dec-2026", "900001;11;21-Dec-2026", "900002;12;21-Dec-2026");

        load("aa", NavLayout.HISTORY, file);

        assertThat(catalogue.priceRevision()).isEqualTo(before + 1);

        load("aa", NavLayout.HISTORY, file);
        load("bb", NavLayout.HISTORY, file);

        assertThat(catalogue.priceRevision()).isEqualTo(before + 1);
    }

    @Test
    void aLatestFileMovesItForANewNameOrCategoryButNotForTheSameDetails() {
        load("aa", NavLayout.LATEST, latest("Fund A"));
        long first = catalogue.priceRevision();

        load("bb", NavLayout.LATEST, latest("Fund A"));
        assertThat(catalogue.priceRevision()).isEqualTo(first);

        load("cc", NavLayout.LATEST, latest("Fund B"));
        assertThat(catalogue.priceRevision()).isEqualTo(first + 1);

        jdbc.update("update marketdata.nav_scheme set category = 'Another heading'");
        assertThat(catalogue.priceRevision()).isEqualTo(first + 2);
    }

    @Test
    void approvingAHeldPriceMovesItAndRejectingOneDoesNot() {
        load("aa", NavLayout.HISTORY, history("900001;10;21-Dec-2026"));
        load("bb", NavLayout.HISTORY, history("900001;20;21-Dec-2026"));
        load("cc", NavLayout.HISTORY, history("900001;30;21-Dec-2026"));
        long held = catalogue.priceRevision();

        review.reject(idOf("30"));
        assertThat(catalogue.priceRevision()).isEqualTo(held);

        review.accept(idOf("20"));
        assertThat(catalogue.priceRevision()).isEqualTo(held + 1);
    }

    @Test
    void anyOtherWriteMovesItAndOneThatTouchesNoRowDoesNot() {
        load("aa", NavLayout.HISTORY, history("900001;10;21-Dec-2026"));
        long loaded = catalogue.priceRevision();

        jdbc.update("update marketdata.nav set nav = nav");
        jdbc.update("delete from marketdata.nav where scheme_code = 1");
        assertThat(catalogue.priceRevision()).isEqualTo(loaded);

        jdbc.update("delete from marketdata.nav");
        assertThat(catalogue.priceRevision()).isEqualTo(loaded + 1);

        jdbc.execute("truncate table marketdata.nav");
        assertThat(catalogue.priceRevision()).isEqualTo(loaded + 2);
    }

    @Test
    void aRolledBackWriteDoesNotMoveIt() {
        load("aa", NavLayout.HISTORY, history("900001;10;21-Dec-2026"));
        long loaded = catalogue.priceRevision();

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("delete from marketdata.nav");
        });

        assertThat(catalogue.priceRevision()).isEqualTo(loaded);
    }

    private long idOf(String nav) {
        return jdbc.queryForObject(
                "select id from marketdata.nav_held where split_part(raw_line, ';', 7) = ?", Long.class, nav);
    }

    private void load(String sha256, NavLayout layout, String text) {
        NavFile file = new NavFile(sha256, "http://localhost/" + sha256, "data/nav/" + sha256 + ".gz", 123,
                CLOCK.instant());
        NavLoad load;
        try {
            load = loader.prepare(file, NavParser.parse(layout, new StringReader(text)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        new TransactionTemplate(transactions).executeWithoutResult(status -> load.writes().run());
    }

    /** Short rows: scheme code, NAV, date. */
    private static String history(String... rows) {
        StringBuilder text = new StringBuilder(HISTORY_HEADER).append('\n');
        for (String row : rows) {
            String[] fields = row.split(";");
            text.append(String.join(";", fields[0], "Fund " + fields[0], "", "", "", "", fields[1], fields[2]))
                    .append('\n');
        }
        return text.toString();
    }

    private static String latest(String name) {
        return LATEST_HEADER + "\n\nOpen Ended Schemes(Equity Scheme - Large Cap Fund)\n\nA Mutual Fund\n\n"
                + "900001;;;" + name + ";Direct Plan;Growth;10;21-Dec-2026\n";
    }
}
