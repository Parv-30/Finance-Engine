package com.financeengine.architecture.connectionfixture;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Deliberately wrong: each method goes around the test database check. Never run. */
final class OpensItsOwnConnections {

    static final class UsesDriverManager {
        Connection open() throws SQLException {
            return DriverManager.getConnection("jdbc:postgresql:unused");
        }
    }

    static final class UsesSimpleDriverDataSource {
        Object open() {
            return new SimpleDriverDataSource();
        }
    }

    static final class UsesDataSourceBuilder {
        Object open() {
            return DataSourceBuilder.create();
        }
    }

    static final class ReplacesInitializers {
        void replace(SpringApplication application) {
            application.setInitializers(List.of());
        }
    }
}
