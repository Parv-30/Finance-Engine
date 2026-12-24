package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** What the database itself refuses. Made-up values. */
@DatabaseTest
class StatementSchemaIT {

    private static final String COMPANY = "'00000000-0000-0000-0000-000000000001'";
    private static final String DOCUMENT = "'00000000-0000-0000-0000-000000000002'";
    private static final String HELD = "'00000000-0000-0000-0000-000000000003'";
    private static final String ACCEPTED = "'00000000-0000-0000-0000-000000000004'";

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void seed() {
        run("insert into filings.company (id, name, industry, status) values (" + COMPANY
                + ", 'Alpha', 'GENERAL', 'LISTED')");
        run("insert into filings.document (id, company_id, sha256, source, original_name, kind, status, "
                + "first_seen_at, stored_at) values (" + DOCUMENT + ", " + COMPANY + ", '" + "a".repeat(64)
                + "', 'INBOX', 'x.pdf', 'UNKNOWN', 'STORED', now(), now())");
        statement(HELD, 1, "HELD");
        transaction.executeWithoutResult(status -> {
            statement(ACCEPTED, 2, "ACCEPTED");
            figure(ACCEPTED, "'revenue', 1, 1, null, null");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "delete from filings.statement",
        "delete from filings.figure",
        "update filings.figure set value = 2",
        "update filings.statement set status = 'HELD' where revision = 2",
        "update filings.statement set status = 'REJECTED' where revision = 2",
        "update filings.statement set unit_scale = 1000, status = 'ACCEPTED', decision_note = 'ok' where revision = 1",
        "update filings.statement set hold_reasons = 'none', status = 'ACCEPTED', decision_note = 'ok' where revision = 1"})
    void whatWasRecordedCannotBeChanged(String change) {
        refused(change, "never changed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "update filings.statement set status = 'ACCEPTED', decision_note = 'ok' where revision = 1",
        "update filings.statement set status = 'REJECTED' where revision = 1"})
    void aHeldStatementCanBeDecided(String decision) {
        run(decision);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "' '"})
    void aHeldStatementIsNotAcceptedWithoutANote(String note) {
        refused("update filings.statement set status = 'ACCEPTED', decision_note = " + note
                + " where revision = 1", "needs a note");
    }

    @ParameterizedTest
    @ValueSource(strings = {HELD, ACCEPTED})
    void aRecordedStatementTakesNoMoreFigures(String statement) {
        assertThatThrownBy(() -> figure(statement, "'equity', 1, 1, null, null"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("only with their statement");
    }

    @Test
    void aRevisionIsUnique() {
        assertThatThrownBy(() -> statement("gen_random_uuid()", 1, "HELD"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("constraint");
    }

    @ParameterizedTest
    @ValueSource(strings = {"'equity', 1, null, null, null", "'equity', 1, 1, 'Tag', 'c'",
        "'equity', 1, null, 'Tag', null"})
    void aFigureNeedsAPageOrATagAndContext(String values) {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            statement("'00000000-0000-0000-0000-000000000005'", 3, "HELD");
            figure("'00000000-0000-0000-0000-000000000005'", values);
        })).isInstanceOf(DataAccessException.class).hasMessageContaining("constraint");
    }

    private void figure(String statement, String values) {
        run("insert into filings.figure (statement_id, item, value, page, tag, context) values (" + statement
                + ", " + values + ")");
    }

    private void statement(String id, int revision, String status) {
        run("insert into filings.statement (id, company_id, period_end, months, basis, revision, currency, "
                + "unit_scale, document_id, origin, recorded_at, status, hold_reasons) values (" + id + ", "
                + COMPANY + ", '2026-03-31', 12, 'STANDALONE', " + revision + ", 'INR', 1, " + DOCUMENT
                + ", 'SHEET', now(), '" + status + "', '')");
    }

    private void run(String sql) {
        jdbc.sql(sql).update();
    }

    private void refused(String sql, String reason) {
        assertThatThrownBy(() -> run(sql)).isInstanceOf(DataAccessException.class).hasMessageContaining(reason);
    }
}
