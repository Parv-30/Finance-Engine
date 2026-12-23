package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** V5 on a database with data, rebuilt as it was before V5 in a transaction that is rolled back. */
@DatabaseTest
class NavJobsMigrationIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void storedRowsAreMarkedAsTheFirstReadersAndTheFilesCoverNoMoreThanIsKnown() {
        beforeV5(() -> {
            jdbc.update("""
                    insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at)
                    values ('aa', 'HISTORY', 'url', 'path', 1, now())
                    """);
            jdbc.update("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                    + "values (900001, 'Made-up Fund', '2026-12-22')");
            jdbc.update("insert into marketdata.nav values (900001, '2026-12-22', 12.3400, 'aa', 3)");
            jdbc.update("insert into marketdata.nav_coverage (id, covered_through, full_from) "
                    + "values (1, '2026-12-23', '2026-12-16')");

            run("V5__nav_jobs.sql");

            assertThat(one("select concat_ws(' ', nav, reader_version) from marketdata.nav"))
                    .isEqualTo("12.3400 1");
            assertThat(one("select followed_only::text from marketdata.nav_file")).isEqualTo("false");
            assertThat(one("select concat_ws(' ', covered_through, full_from, files_from) "
                    + "from marketdata.nav_coverage")).isEqualTo("2026-12-23 2026-12-16 2026-12-16");
            assertThat(one("select count(*)::text from marketdata.nav_job")).isEqualTo("0");
        });
    }

    private String one(String query) {
        return jdbc.queryForObject(query, String.class);
    }

    private void beforeV5(Runnable test) {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("drop schema marketdata cascade");
            jdbc.execute("create schema marketdata");
            run("V1__nav.sql");
            run("V2__nav_conflicts.sql");
            run("V3__nav_completeness.sql");
            run("V4__held_decisions.sql");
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
