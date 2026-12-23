package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * V3 on a database that already holds phase 1 rows. Each test rebuilds the schema as it was before
 * V3, all in a transaction that is rolled back.
 */
@DatabaseTest
class NavCompletenessMigrationIT {

    private static final List<String> PHASE_ONE_ROWS = List.of(
            "select sha256 || ' ' || source || ' ' || fetched_at from marketdata.nav_file",
            "select scheme_code || ' ' || name || ' ' || latest_nav_date from marketdata.nav_scheme",
            "select scheme_code || ' ' || nav_date || ' ' || nav from marketdata.nav order by nav_date",
            "select id || ' ' || raw_line || ' ' || nav_date from marketdata.nav_held",
            "select id || ' ' || covered_through from marketdata.nav_coverage");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void phaseOneRowsAreKeptAndCoverageClaimsNoMoreThanItsLastDate() {
        inThePhaseOneSchema(() -> {
            seedPhaseOneRows();
            List<List<String>> before = rows();

            run("V3__nav_completeness.sql");

            assertThat(rows()).isEqualTo(before).allSatisfy(table -> assertThat(table).isNotEmpty());
            assertThat(jdbc.queryForList("select full_from::text from marketdata.nav_coverage", String.class))
                    .containsExactly("2026-12-23");
            assertThat(jdbc.queryForList("select * from marketdata.followed_scheme")).isEmpty();
        });
    }

    @Test
    void withNothingCoveredYetThereIsStillNoCoverage() {
        inThePhaseOneSchema(() -> {
            run("V3__nav_completeness.sql");

            assertThat(jdbc.queryForList("select * from marketdata.nav_coverage")).isEmpty();
        });
    }

    // Rows as phase 1 held them: the line and the reason, and no more.
    @Test
    void rowsAlreadyHeldAreTiedToTheirFundAndDateWhereTheLineSaysBoth() {
        inThePhaseOneSchema(() -> {
            seedPhaseOneRows();
            jdbc.update("delete from marketdata.nav_held");
            holdOld("NAV is not a decimal of zero or more", "900001;Fund;;;;;N.A.;14-Dec-2026");
            holdOld("zero NAV after a real price", "900001;Fund;;;;;0; 15-Dec-2026 ");
            holdOld("wrong field count", "900002;Fu;nd;;;;;1;16-Dec-2026");
            holdOld("wrong field count", "900003;Fund;;;;;1");
            holdOld("wrong field count", "abc;Fund;16-Dec-2026");
            holdOld("NAV is not a decimal of zero or more", "900004;Fund;;;;;x;31-Feb-2026");
            holdOld("NAV is not a decimal of zero or more", "900005;Fund;;;;;x;01-Jan-0000");
            holdOld("NAV is not a decimal of zero or more", "900006;Fund;;;;;x;21-Foo-2026");
            holdOld("date is after today", "900007;Fund;;;;;1;17-Dec-2026");
            holdOld("differs from the stored NAV", "900008;Fund;;;;;1;18-Dec-2026");

            run("V3__nav_completeness.sql");

            assertThat(jdbc.queryForList("""
                    select concat_ws(' ', gap_scheme_code, gap_date) from marketdata.nav_held
                    where gap_scheme_code is not null or gap_date is not null
                    order by gap_date
                    """, String.class))
                    .containsExactly("900001 2026-12-14", "900001 2026-12-15", "900002 2026-12-16");
            assertThat(jdbc.queryForObject("select count(*) from marketdata.nav_held", Integer.class))
                    .isEqualTo(10);
        });
    }

    private void holdOld(String reason, String line) {
        jdbc.update("""
                insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at)
                values ('aa', 5, ?, ?, now())
                """, line, reason);
    }

    private void inThePhaseOneSchema(Runnable test) {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("drop schema marketdata cascade");
            jdbc.execute("create schema marketdata");
            run("V1__nav.sql");
            run("V2__nav_conflicts.sql");
            test.run();
        });
    }

    private void seedPhaseOneRows() {
        jdbc.update("""
                insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at)
                values ('aa', 'HISTORY', 'url', 'path', 1, now())
                """);
        jdbc.update("""
                insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date)
                values (900001, 'Made-up Fund', '2026-12-22')
                """);
        jdbc.update("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                values (900001, '2026-12-21', 12.21, 'aa', 2), (900001, '2026-12-22', 12.3400, 'aa', 3)
                """);
        jdbc.update("""
                insert into marketdata.nav_held
                    (file_sha256, line_number, raw_line, reason, held_at, scheme_code, nav_date)
                values ('aa', 4, 'line', 'conflicting prices', now(), 900001, '2026-12-18')
                """);
        jdbc.update("insert into marketdata.nav_coverage (id, covered_through) values (1, '2026-12-23')");
    }

    private List<List<String>> rows() {
        return PHASE_ONE_ROWS.stream().map(query -> jdbc.queryForList(query, String.class)).toList();
    }

    private void run(String migration) {
        jdbc.execute((ConnectionCallback<Void>) (Connection connection) -> {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/marketdata/" + migration));
            return null;
        });
    }
}
