package com.financeengine.architecture.connectionfixture;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.pool.HikariPool;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.jdbc.DriverDataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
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

    static final class UsesDriverManagerDataSource {
        Object open() {
            return new DriverManagerDataSource();
        }
    }

    static final class UsesHikariDataSource {
        Object open() {
            return new HikariDataSource();
        }
    }

    static final class UsesPostgresSimpleDataSource {
        Object open() {
            return new org.postgresql.ds.PGSimpleDataSource();
        }
    }

    static final class UsesAnotherPostgresDataSource {
        Object open() {
            return new org.postgresql.xa.PGXADataSource();
        }
    }

    static final class UsesPostgresDataSourceFactory {
        Object open() {
            return new org.postgresql.osgi.PGDataSourceFactory();
        }
    }

    static final class UsesPostgresDriver {
        Object open() {
            return new org.postgresql.Driver();
        }
    }

    static final class GivesFlywayAUrl {
        void configure() {
            Flyway.configure().dataSource("jdbc:postgresql:unused", "unused", "unused");
        }
    }

    static final class GivesFlywayAUrlInAMap {
        void configure() {
            Flyway.configure().configuration(Map.of("flyway.url", "jdbc:postgresql:unused"));
        }
    }

    static final class GivesFlywayAUrlInProperties {
        void configure(Properties properties) {
            Flyway.configure().configuration(properties);
        }
    }

    static final class GivesClassicFlywayADataSource {
        void configure(ClassicConfiguration configuration) {
            configuration.setDataSource("jdbc:postgresql:unused", "unused", "unused");
        }
    }

    static final class GivesClassicFlywayAUrl {
        void configure(ClassicConfiguration configuration) {
            configuration.setUrl("jdbc:postgresql:unused");
        }
    }

    static final class UsesFlywayDataSource {
        Object type() {
            return DriverDataSource.class;
        }
    }

    static final class ConfiguresClassicFlywayFromAMap {
        void configure(ClassicConfiguration configuration) {
            configuration.configure(Map.of("flyway.url", "jdbc:postgresql:unused"));
        }
    }

    static final class ConfiguresClassicFlywayFromProperties {
        void configure(ClassicConfiguration configuration, Properties properties) {
            configuration.configure(properties);
        }
    }

    static final class LoadsFlywayEnvironmentVariables {
        void configure() {
            Flyway.configure().envVars();
        }
    }

    static final class LoadsFlywayDefaultFiles {
        void configure() {
            Flyway.configure().loadDefaultConfigurationFiles();
        }
    }

    static final class LoadsFlywayDefaultFilesWithAnEncoding {
        void configure() {
            Flyway.configure().loadDefaultConfigurationFiles("UTF-8");
        }
    }

    static final class LoadsClassicFlywayEnvironmentVariables {
        void configure(ClassicConfiguration configuration) {
            configuration.configureUsingEnvVars();
        }
    }

    static final class UsesHikariPool {
        Object type() {
            return HikariPool.class;
        }
    }

    static final class ReferencesInitializerReplacement {
        Consumer<List<ApplicationContextInitializer<?>>> replacer(SpringApplication application) {
            return application::setInitializers;
        }
    }

    static final class ReferencesFlywayUrlSetter {
        Consumer<String> setter(ClassicConfiguration configuration) {
            return configuration::setUrl;
        }
    }

    static final class ReplacesInitializers {
        void replace(SpringApplication application) {
            application.setInitializers(List.of());
        }
    }
}
