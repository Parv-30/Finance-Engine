package com.financeengine.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;

class TestDatabaseInitializerTest {

    @Test
    void forcesTheTestDatabaseOverOtherSettings() {
        var context = new GenericApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("redirect", Map.of(
                "spring.datasource.url", "jdbc:postgresql://localhost:5432/finance_engine",
                "spring.datasource.username", "someone")));

        new TestDatabaseInitializer().initialize(context);

        assertThat(context.getEnvironment().getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://localhost:5432/finance_engine_test");
        assertThat(context.getEnvironment().getProperty("spring.datasource.username")).isEqualTo("finance");
    }

    @Test
    void dataSourceOfAnotherDatabaseIsRejectedBeforeAnyChange() throws SQLException {
        var database = new FakeDatabase("finance_engine");
        var context = contextWith(database.dataSource());

        new TestDatabaseInitializer().initialize(context);

        assertThatThrownBy(context::refresh)
                .rootCause()
                .hasMessageContaining("\"finance_engine\"");
        verify(database.statement(), never()).execute(anyString());
        verify(database.connection(), never()).prepareStatement(anyString());
    }

    @Test
    void separateFlywayConnectionIsRejected() throws SQLException {
        var database = new FakeDatabase("finance_engine_test");
        var context = contextWith(database.dataSource());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("flyway", Map.of(
                "spring.flyway.url", "jdbc:postgresql://localhost:5432/finance_engine")));

        new TestDatabaseInitializer().initialize(context);

        assertThatThrownBy(context::refresh)
                .rootCause()
                .hasMessageContaining("spring.flyway.url");
        verifyNoInteractions(database.dataSource());
    }

    /** A process started by a test keeps the parent's data and takes no lock. */
    @Test
    void resetSwitchedOffIssuesNoSqlBeyondTheNameCheck() throws SQLException {
        var database = new FakeDatabase("finance_engine_test");
        var context = contextWith(database.dataSource());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("child", Map.of(
                "finance.test.reset-schemas", "false")));

        new TestDatabaseInitializer().initialize(context);
        context.refresh();

        verify(database.statement()).executeQuery("select current_database()");
        verify(database.statement()).close();
        verifyNoMoreInteractions(database.statement());
        verify(database.connection(), never()).prepareStatement(anyString());
        context.close();
    }

    private static GenericApplicationContext contextWith(DataSource dataSource) {
        var context = new GenericApplicationContext();
        context.registerBean("dataSource", DataSource.class, () -> dataSource);
        return context;
    }
}
