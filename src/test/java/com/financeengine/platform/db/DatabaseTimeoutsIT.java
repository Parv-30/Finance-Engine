package com.financeengine.platform.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import com.zaxxer.hikari.HikariConfig;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class DatabaseTimeoutsIT {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private Flyway flyway;

    @Test
    void poolHasItsSizeAndConnectionWait() throws SQLException {
        HikariConfig pool = dataSource.unwrap(HikariConfig.class);

        assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
        assertThat(pool.getConnectionTimeout()).isEqualTo(5_000);
    }

    @Test
    void serverHasTheSessionTimeouts() {
        assertThat(setting("statement_timeout")).isEqualTo("20s");
        assertThat(setting("lock_timeout")).isEqualTo("10s");
        assertThat(setting("idle_in_transaction_session_timeout")).isEqualTo("30s");
    }

    @Test
    void driverHasTheSocketTimeout() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getNetworkTimeout()).isEqualTo(30_000);
        }
    }

    /** The driver does not report this one from a connection, so it is read from what the pool gives it. */
    @Test
    void driverIsGivenTheConnectTimeout() throws SQLException {
        assertThat(dataSource.unwrap(HikariConfig.class).getDataSourceProperties().get("connectTimeout"))
                .hasToString("5");
    }

    @Test
    void migrationsUseTheSamePool() throws SQLException {
        DataSource migrations = flyway.getConfiguration().getDataSource();

        assertThat(migrations.unwrap(HikariConfig.class)).isSameAs(dataSource.unwrap(HikariConfig.class));
    }

    private String setting(String name) {
        return jdbc.sql("select current_setting(?)").param(name).query(String.class).single();
    }
}
