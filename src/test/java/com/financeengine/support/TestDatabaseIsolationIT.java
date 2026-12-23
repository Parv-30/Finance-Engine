package com.financeengine.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TestDatabaseIsolationIT {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    @AfterAll
    static void dropScratchTable(@Autowired JdbcClient jdbc) {
        jdbc.sql("DROP TABLE IF EXISTS engine.scratch").update();
    }

    @Test
    @Order(1)
    void leavesARowInAScratchTable() {
        jdbc.sql("CREATE TABLE engine.scratch (id int)").update();
        jdbc.sql("INSERT INTO engine.scratch VALUES (1)").update();

        assertThat(scratchRows()).isOne();
    }

    @Test
    @Order(2)
    void rowIsGoneBeforeTheNextTestButTheTableAndHistoryRemain() {
        assertThat(scratchRows()).isZero();
        assertThat(jdbc.sql("select to_regclass('engine.flyway_schema_history') is not null")
                .query(Boolean.class).single()).isTrue();
    }

    /** A second instance has its own database session, as a second test run would. */
    @Test
    @Order(3)
    void secondRunIsRefusedAndDropsNothing() {
        assertThatThrownBy(() -> new TestDatabaseReset().resetOnce(() -> dataSource))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Another test run");

        assertThat(scratchRows()).isZero();
    }

    private long scratchRows() {
        return jdbc.sql("select count(*) from engine.scratch").query(Long.class).single();
    }
}
