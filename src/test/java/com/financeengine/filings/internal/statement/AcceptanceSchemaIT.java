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

/** What the database itself refuses of acceptance by checks. Made-up values. */
@DatabaseTest
class AcceptanceSchemaIT {

    private static final String COMPANY = "'00000000-0000-0000-0000-000000000001'";
    private static final String DOCUMENT = "'00000000-0000-0000-0000-000000000002'";
    private static final String READ = "'00000000-0000-0000-0000-000000000003'";

    private static final String BY_CHECKS = "update filings.statement set status = 'ACCEPTED', "
            + "accepted_by = 'CHECKS', evidence = 'made up' where origin = 'PDF'";

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        run("insert into filings.company (id, name, industry, status) values (" + COMPANY
                + ", 'Alpha', 'GENERAL', 'LISTED')");
        run("insert into filings.document (id, company_id, sha256, source, original_name, kind, status, "
                + "first_seen_at, stored_at) values (" + DOCUMENT + ", " + COMPANY + ", '" + "a".repeat(64)
                + "', 'INBOX', 'x.pdf', 'UNKNOWN', 'STORED', now(), now())");
        run("insert into filings.doc_read (id, document_id, period_end, basis, status, created_at) values ("
                + READ + ", " + DOCUMENT + ", '2025-03-31', 'STANDALONE', 'HELD', now())");
        statement(1, "PDF", READ);
        statement(2, "SHEET", "null");
    }

    @Test
    void theChecksAcceptAPdfStatementWithoutANoteAndTheOwnerCanRejectIt() {
        run(BY_CHECKS);
        run("update filings.statement set status = 'REJECTED', decision_note = 'wrong' where origin = 'PDF'");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "update filings.statement set status = 'ACCEPTED', accepted_by = 'CHECKS' where origin = 'PDF'",
        "update filings.statement set status = 'ACCEPTED', accepted_by = 'CHECKS', evidence = 'x' "
                + "where origin = 'SHEET'",
        "update filings.statement set status = 'ACCEPTED', evidence = 'x' where origin = 'PDF'"})
    void nothingElseIsAcceptedWithoutANote(String change) {
        assertThatThrownBy(() -> run(change)).isInstanceOf(DataAccessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "update filings.statement set evidence = 'other' where origin = 'PDF'",
        "update filings.statement set accepted_by = 'OWNER', status = 'REJECTED' where origin = 'PDF'",
        "update filings.statement set status = 'HELD' where origin = 'PDF'"})
    void whatTheChecksAcceptedIsOnlyEverRejected(String change) {
        run(BY_CHECKS);

        assertThatThrownBy(() -> run(change)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("never changed");
    }

    @Test
    void aReadingTakesItsFiguresAndPagesOnlyWhenItIsSaved() {
        run("insert into filings.reading (read_id, reader_version, unit_scale, pages_found, clean) values ("
                + READ + ", '1', 1, true, true)");

        assertThatThrownBy(() -> run("insert into filings.reading_figure (read_id, item, value, page, agreed, "
                + "summed) values (" + READ + ", 'REVENUE', 1, 1, true, false)"))
                .hasMessageContaining("only with their reading");
        assertThatThrownBy(() -> run("insert into filings.reading_page (read_id, page, lines, figures) values ("
                + READ + ", 1, '', '')")).hasMessageContaining("only with their reading");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "update filings.statement set accepted_by = 'CHECKS', evidence = 'x' where origin = 'PDF'",
        "update filings.statement set accepted_by = 'OWNER' where origin = 'PDF'",
        "update filings.statement set evidence = 'x' where origin = 'PDF'",
        "update filings.statement set status = 'REJECTED', accepted_by = 'CHECKS', evidence = 'x' "
                + "where origin = 'PDF'"})
    void whoAcceptedAndOnWhatIsWrittenOnlyByAnAcceptance(String change) {
        assertThatThrownBy(() -> run(change)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void noStatementIsInsertedAsAlreadyAccepted() {
        assertThatThrownBy(() -> run("insert into filings.statement (id, company_id, period_end, months, basis, "
                + "revision, currency, unit_scale, document_id, origin, recorded_at, status, hold_reasons, "
                + "accepted_by, evidence) values (gen_random_uuid(), " + COMPANY + ", '2025-03-31', 12, "
                + "'STANDALONE', 9, 'INR', 1, " + DOCUMENT + ", 'SHEET', now(), 'ACCEPTED', '', 'OWNER', null)"))
                .isInstanceOf(DataAccessException.class);
    }

    private void statement(int revision, String origin, String readId) {
        run("insert into filings.statement (id, company_id, period_end, months, basis, revision, currency, "
                + "unit_scale, document_id, origin, recorded_at, status, hold_reasons, read_id) values ("
                + "gen_random_uuid(), " + COMPANY + ", '2025-03-31', 12, 'STANDALONE', " + revision
                + ", 'INR', 1, " + DOCUMENT + ", '" + origin + "', now(), 'HELD', '', " + readId + ")");
    }

    private void run(String sql) {
        jdbc.sql(sql).update();
    }
}
