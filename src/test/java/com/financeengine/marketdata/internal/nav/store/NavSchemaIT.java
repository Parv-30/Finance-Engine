package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** What the NAV migrations make the database itself refuse or keep. */
@DatabaseTest
class NavSchemaIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.0000", "-1", "NaN"})
    void rejectsANavThatIsNotAPriceAboveZero(String nav) {
        addFileAndScheme();

        assertThatThrownBy(() -> addNav(nav)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("check constraint");
    }

    @Test
    void acceptsANavAboveZero() {
        addFileAndScheme();

        addNav("0.0001");

        assertThat(jdbc.queryForObject("select count(*) from marketdata.nav", Integer.class)).isOne();
    }

    @Test
    void rejectsAHeldRowWhoseFileIsUnknown() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at)
                values ('unknown', 2, 'line', 'reason', now())
                """)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("foreign key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"900001, null", "null, '2026-12-21'"})
    void rejectsAHeldRowWithOnlyHalfOfItsKey(String schemeCodeAndDate) {
        addFileAndScheme();

        assertThatThrownBy(() -> jdbc.update("""
                insert into marketdata.nav_held
                    (file_sha256, line_number, raw_line, reason, held_at, scheme_code, nav_date)
                values ('aa', 2, 'line', 'reason', now(), %s)
                """.formatted(schemeCodeAndDate))).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("check constraint");
    }

    /** Rebuilds the schema as it was before V2, all in a transaction that is rolled back. */
    @Test
    void rowsHeldBeforeTheSecondMigrationAreKeptWithBothNewColumnsEmpty() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("drop schema marketdata cascade");
            jdbc.execute("create schema marketdata");
            run("V1__nav.sql");
            addFileAndScheme();
            jdbc.update("""
                    insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at)
                    values ('aa', 2, 'line', 'differs from the stored NAV', now())
                    """);

            run("V2__nav_conflicts.sql");

            assertThat(jdbc.queryForList("""
                    select concat_ws(' ', raw_line, coalesce(scheme_code::text, 'empty'),
                            coalesce(nav_date::text, 'empty'))
                    from marketdata.nav_held
                    """, String.class)).containsExactly("line empty empty");
        });
    }

    private void run(String migration) {
        jdbc.execute((ConnectionCallback<Void>) (Connection connection) -> {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/marketdata/" + migration));
            return null;
        });
    }

    private void addFileAndScheme() {
        jdbc.update("""
                insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at)
                values ('aa', 'LATEST', 'url', 'path', 1, now())
                """);
        jdbc.update("""
                insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date)
                values (900001, 'Fund', '2026-12-21')
                """);
    }

    private void addNav(String nav) {
        jdbc.update("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                values (900001, '2026-12-21', ?::numeric, 'aa', 2)
                """, nav);
    }
}
