package com.financeengine.support;

import com.financeengine.platform.db.ModuleSchemas;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Empties every module table, but not the migration history, before each test method. A test's
 * background loops are stopped meanwhile: TRUNCATE locks the tables in another order than their
 * queries do, and PostgreSQL then ends one of the two as a deadlock.
 */
public class DatabaseCleanupExtension implements BeforeEachCallback {

    @Override
    public void beforeEach(ExtensionContext context) throws SQLException {
        ApplicationContext application = SpringExtension.getApplicationContext(context);
        BackgroundLoops.pausedFor(application, () -> emptyTables(application.getBean(DataSource.class)));
    }

    private static void emptyTables(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            TestDatabaseGuard.requireTestDatabase(connection);
            List<String> tables = moduleTables(connection);
            if (!tables.isEmpty()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("TRUNCATE TABLE " + String.join(", ", tables));
                }
            }
        }
    }

    private static List<String> moduleTables(Connection connection) throws SQLException {
        String query = """
                select format('%I.%I', schemaname, tablename) from pg_tables
                where schemaname = any (?) and tablename <> 'flyway_schema_history'
                """;
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setArray(1, connection.createArrayOf("text", ModuleSchemas.NAMES.toArray()));
            try (ResultSet result = statement.executeQuery()) {
                List<String> tables = new ArrayList<>();
                while (result.next()) {
                    tables.add(result.getString(1));
                }
                return tables;
            }
        }
    }
}
