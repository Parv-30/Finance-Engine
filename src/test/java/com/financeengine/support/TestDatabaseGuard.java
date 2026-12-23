package com.financeengine.support;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Stops test code from changing any database other than the test database. */
final class TestDatabaseGuard {

    static final String TEST_DATABASE = "finance_engine_test";

    private TestDatabaseGuard() {
    }

    static void requireTestDatabase(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select current_database()")) {
            String name = result.next() ? result.getString(1) : null;
            if (!TEST_DATABASE.equals(name)) {
                throw new IllegalStateException("Tests may only use database " + TEST_DATABASE
                        + ", but this connection is to \"" + name + "\". Nothing was changed.");
            }
        }
    }
}
