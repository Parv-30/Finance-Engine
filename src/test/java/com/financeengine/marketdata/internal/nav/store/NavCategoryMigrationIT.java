package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** V6 on a database with data, rebuilt as it was before V6 in a transaction that is rolled back. */
@DatabaseTest
class NavCategoryMigrationIT {

    private static final List<String> ROWS = List.of(
            "select sha256 || ' ' || source || ' ' || followed_only from marketdata.nav_file",
            "select scheme_code || ' ' || name || ' ' || latest_nav_date from marketdata.nav_scheme",
            "select scheme_code || ' ' || nav_date || ' ' || nav from marketdata.nav",
            "select id || ' ' || kind || ' ' || status || ' ' || sequence from marketdata.nav_job");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void storedRowsAreKeptAndTakeTheDefaults() {
        beforeV6(() -> {
            seed();
            List<List<String>> before = rows();

            run("V6__fund_category.sql");

            assertThat(rows()).isEqualTo(before).allSatisfy(table -> assertThat(table).isNotEmpty());
            assertThat(one("select count(*)::text from marketdata.nav_scheme where category is null"))
                    .isEqualTo("1");
            assertThat(one("select direct_growth_too::text from marketdata.nav_file")).isEqualTo("false");
            assertThat(one("select scope from marketdata.nav_job")).isEqualTo("HELD");
        });
    }

    @Test
    void aJobHasOneOfTheTwoScopes() {
        beforeV6(() -> {
            seed();
            run("V6__fund_category.sql");
            jdbc.update("update marketdata.nav_job set scope = 'DIRECT_GROWTH'");

            assertThatThrownBy(() -> jdbc.update("update marketdata.nav_job set scope = 'ALL'"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("check constraint");
        });
    }

    private void seed() {
        jdbc.update("""
                insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at)
                values ('aa', 'HISTORY', 'url', 'path', 1, now())
                """);
        jdbc.update("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (900001, 'Made-up Fund', '2026-12-22')");
        jdbc.update("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                values (900001, '2026-12-22', 12.3400, 'aa', 3)
                """);
        jdbc.update("""
                insert into marketdata.nav_job (id, kind, status, scheme_codes, sequence, created_at)
                values (gen_random_uuid(), 'BACKFILL', 'RUNNING', '{900001}', 2, now())
                """);
    }

    private String one(String query) {
        return jdbc.queryForObject(query, String.class);
    }

    private List<List<String>> rows() {
        return ROWS.stream().map(query -> jdbc.queryForList(query, String.class)).toList();
    }

    private void beforeV6(Runnable test) {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("drop schema marketdata cascade");
            jdbc.execute("create schema marketdata");
            run("V1__nav.sql");
            run("V2__nav_conflicts.sql");
            run("V3__nav_completeness.sql");
            run("V4__held_decisions.sql");
            run("V5__nav_jobs.sql");
            test.run();
        });
    }

    private void run(String migration) {
        jdbc.execute((ConnectionCallback<Void>) (Connection connection) -> {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/marketdata/" + migration));
            return null;
        });
    }
}
