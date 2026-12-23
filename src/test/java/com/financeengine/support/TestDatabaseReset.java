package com.financeengine.support;

import com.financeengine.platform.db.ModuleSchemas;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.function.Supplier;
import javax.sql.DataSource;

/**
 * Takes the test database for this test run and empties it of module schemas. The advisory lock
 * belongs to a database session, so its connection stays open until the JVM exits.
 */
final class TestDatabaseReset {

    // Any fixed number: all that matters is that every test run asks for the same one.
    private static final long LOCK_KEY = 7_031_001L;

    private Connection lockHolder;

    synchronized void resetOnce(Supplier<DataSource> dataSource) {
        if (lockHolder != null) {
            return;
        }
        try {
            Connection connection = dataSource.get().getConnection();
            try {
                TestDatabaseGuard.requireTestDatabase(connection);
                lock(connection);
                dropModuleSchemas(connection);
                lockHolder = connection;
            } finally {
                if (lockHolder == null) {
                    connection.close();
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not reset the test database: " + e.getMessage(), e);
        }
    }

    private static void lock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
            statement.setLong(1, LOCK_KEY);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || !result.getBoolean(1)) {
                    throw new IllegalStateException("Another test run is using "
                            + TestDatabaseGuard.TEST_DATABASE + ". Wait for it to finish, then run again.");
                }
            }
        }
    }

    private static void dropModuleSchemas(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String schema : ModuleSchemas.NAMES) {
                statement.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }
}
