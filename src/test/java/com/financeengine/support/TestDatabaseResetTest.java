package com.financeengine.support;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class TestDatabaseResetTest {

    private final TestDatabaseReset reset = new TestDatabaseReset();

    @Test
    void dropsTheSevenSchemasOnlyOnceAndKeepsTheConnectionOpen() throws SQLException {
        var database = new FakeDatabase("finance_engine_test");

        reset.resetOnce(database::dataSource);
        reset.resetOnce(database::dataSource);

        for (String schema : new String[] {"engine", "marketdata", "filings", "research", "portfolio", "ai", "interests"}) {
            verify(database.statement()).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
        verify(database.statement(), times(7)).execute(anyString());
        verify(database.connection(), never()).close();
    }

    @Test
    void heldLockFailsClearlyAndDropsNothing() throws SQLException {
        var database = new FakeDatabase("finance_engine_test");
        database.lockIsFree(false);

        assertThatThrownBy(() -> reset.resetOnce(database::dataSource))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Another test run");
        verify(database.statement(), never()).execute(anyString());
        verify(database.connection()).close();
    }

    @Test
    void anotherDatabaseIsNeitherLockedNorDropped() throws SQLException {
        var database = new FakeDatabase("finance_engine");

        assertThatThrownBy(() -> reset.resetOnce(database::dataSource))
                .isInstanceOf(IllegalStateException.class);
        verify(database.connection(), never()).prepareStatement(anyString());
        verify(database.statement(), never()).execute(anyString());
    }
}
