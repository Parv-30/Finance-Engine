package com.financeengine.portfolio.internal.store;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the database itself refuses. Made-up values. */
@DatabaseTest
class PortfolioSchemaIT {

    private static final String SIP = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        jdbc.sql("insert into portfolio.sip (id, scheme_code, amount, day_of_month, start_date, created_at) "
                + "values ('" + SIP + "', 101, 100, 5, '2026-01-01', now())").update();
        txn("'" + SIP + "', '2026-01-05'", "'BUY'", "100", "'PENDING', null, null, null, null").run();
    }

    @Test
    void aSipHasOneRowForADueDate() {
        refused(txn("'" + SIP + "', '2026-01-05'", "'BUY'", "100", "'PENDING', null, null, null, null"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "'NaN'", "1000000000"})
    void anAmountMustBePositiveAndBelowTheLimit(String amount) {
        refused(txn("null, null", "'BUY'", amount, "'PENDING', null, null, null, null"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "'ALLOTTED', null, null, null, null",
        "'PENDING', 1, 'ENTERED', null, null",
        "'ALLOTTED', 1, null, null, null",
        "'ALLOTTED', 1, 'NAV', null, null",
        "'ALLOTTED', 1, 'ENTERED', 10, '2026-01-05'",
        "'DONE', null, null, null, null"
    })
    void statusUnitsAndPriceMustAgree(String values) {
        refused(txn("null, null", "'BUY'", "100", values));
    }

    @Test
    void aSellHasEnteredUnits() {
        refused(txn("null, null", "'SELL'", "100", "'PENDING', null, null, null, null"));
        refused(txn("null, null", "'SELL'", "100", "'ALLOTTED', 1, 'NAV', 10, '2026-01-05'"));
    }

    @Test
    void aSipRowHasBothItsSipAndItsDueDate() {
        refused(txn("'" + SIP + "', null", "'BUY'", "100", "'PENDING', null, null, null, null"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 32})
    void aDayOfTheMonthIsFromOneToThirtyOne(int day) {
        refused(() -> jdbc.sql("insert into portfolio.sip (id, scheme_code, amount, day_of_month, start_date, "
                + "created_at) values (gen_random_uuid(), 101, 100, " + day + ", '2026-01-01', now())").update());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "null, null, 'BUY', 'PENDING', 'CONFIRMED'",
        "'00000000-0000-0000-0000-000000000001', '2026-02-05', 'BUY', 'PENDING', 'FAILED'",
        "'00000000-0000-0000-0000-000000000001', '2026-02-05', 'BUY', 'SKIPPED', 'CONFIRMED'",
        "'00000000-0000-0000-0000-000000000001', '2026-02-05', 'BUY', 'SKIPPED', 'LOST'"
    })
    void aPaymentAnswerMustFitItsRow(String values) {
        String[] parts = values.split(", ");
        refused(() -> jdbc.sql("insert into portfolio.txn (id, sip_id, due_date, scheme_code, kind, trade_date, "
                + "amount, status, payment, created_at, updated_at) values (gen_random_uuid(), " + parts[0] + ", "
                + parts[1] + ", 101, " + parts[2] + ", '2026-02-05', 100, " + parts[3] + ", " + parts[4]
                + ", now(), now())").update());
    }

    private Runnable txn(String sipAndDue, String kind, String amount, String rest) {
        return () -> jdbc.sql("insert into portfolio.txn (id, sip_id, due_date, scheme_code, kind, trade_date, "
                + "amount, status, units, units_source, nav, nav_date, created_at, updated_at) values "
                + "(gen_random_uuid(), " + sipAndDue + ", 101, " + kind + ", '2026-01-05', " + amount + ", "
                + rest + ", now(), now())").update();
    }

    private static void refused(Runnable insert) {
        assertThatThrownBy(insert::run).isInstanceOf(DataIntegrityViolationException.class);
    }
}
