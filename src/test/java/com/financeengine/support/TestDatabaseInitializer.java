package com.financeengine.support;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/**
 * Points every application started from the test classpath at the test database. Registered in
 * {@code META-INF/spring.factories}, so no annotation or profile has to be remembered.
 */
public class TestDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final TestDatabaseReset RESET = new TestDatabaseReset();

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("testDatabase", Map.of(
                "spring.datasource.url",
                "jdbc:postgresql://localhost:5432/" + TestDatabaseGuard.TEST_DATABASE,
                "spring.datasource.username", "finance")));
        context.getBeanFactory().addBeanPostProcessor(guardDataSources(context.getEnvironment()));
    }

    private static BeanPostProcessor guardDataSources(Environment environment) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!(bean instanceof DataSource dataSource)) {
                    return bean;
                }
                // Flyway would open its own connection from this, out of reach of the check.
                if (environment.containsProperty("spring.flyway.url")) {
                    throw new IllegalStateException("Tests must not set spring.flyway.url.");
                }
                check(dataSource);
                // False for a process started by a test, which must keep the parent's data.
                if (environment.getProperty("finance.test.reset-schemas", Boolean.class, true)) {
                    RESET.resetOnce(() -> ownConnections(dataSource));
                }
                return new DelegatingDataSource(dataSource);
            }
        };
    }

    // A pool would close the lock's connection along with its application context.
    private static DataSource ownConnections(DataSource pool) {
        return DataSourceBuilder.derivedFrom(pool).type(SimpleDriverDataSource.class).build();
    }

    private static void check(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            TestDatabaseGuard.requireTestDatabase(connection);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not check the test database: " + e.getMessage(), e);
        }
    }
}
