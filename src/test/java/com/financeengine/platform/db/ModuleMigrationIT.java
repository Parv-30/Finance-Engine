package com.financeengine.platform.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.financeengine.support.DatabaseTest;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class ModuleMigrationIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private FlywayMigrationStrategy strategy;

    @Test
    void runsAgainstTheTestDatabase() {
        assertThat(jdbc.sql("select current_database()").query(String.class).single())
                .isEqualTo("finance_engine_test");
    }

    @Test
    void eachModuleSchemaHasItsOwnHistoryTable() {
        assertThat(schemasWithAHistoryTable()).containsExactlyInAnyOrder(
                "engine", "marketdata", "filings", "research", "portfolio", "ai", "interests");
    }

    @Test
    void migratingAgainSucceeds() {
        assertThatCode(() -> strategy.migrate(flyway)).doesNotThrowAnyException();

        assertThat(schemasWithAHistoryTable()).hasSize(7);
    }

    private List<String> schemasWithAHistoryTable() {
        return jdbc.sql("select schemaname from pg_tables where tablename = 'flyway_schema_history'")
                .query(String.class)
                .list();
    }
}
