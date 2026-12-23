package com.financeengine.support;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestDatabaseGuardTest {

    @Test
    void acceptsTheTestDatabase() throws SQLException {
        var database = new FakeDatabase("finance_engine_test");

        assertThatCode(() -> TestDatabaseGuard.requireTestDatabase(database.connection()))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"finance_engine", "postgres", "finance_engine_test_copy", "FINANCE_ENGINE_TEST"})
    void rejectsEveryOtherDatabase(String name) throws SQLException {
        var database = new FakeDatabase(name);

        assertThatThrownBy(() -> TestDatabaseGuard.requireTestDatabase(database.connection()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("\"" + name + "\"")
                .hasMessageContaining("finance_engine_test");
    }
}
