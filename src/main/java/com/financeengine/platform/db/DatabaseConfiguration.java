package com.financeengine.platform.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

@org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
class DatabaseConfiguration {

    /** Runs before any connection is made, so a missing password is reported by its name. */
    @Bean
    static BeanFactoryPostProcessor databasePasswordCheck(Environment environment) {
        return beanFactory -> {
            if (!StringUtils.hasText(environment.getProperty("spring.datasource.password"))) {
                throw new IllegalStateException("DB_PASSWORD is blank or missing. "
                        + "Set it in .env in the project root or as an environment variable.");
            }
        };
    }

    /** Replaces Boot's single run: each module keeps its own history and version numbers. */
    @Bean
    FlywayMigrationStrategy perModuleMigrations() {
        return flyway -> ModuleSchemas.NAMES.forEach(schema -> migrate(flyway.getConfiguration(), schema));
    }

    private static void migrate(Configuration shared, String schema) {
        Flyway.configure(shared.getClassLoader())
                .configuration(shared)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration/" + schema)
                .load()
                .migrate();
    }
}
