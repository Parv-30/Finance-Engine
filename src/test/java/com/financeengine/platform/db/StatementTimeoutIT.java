package com.financeengine.platform.db;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.sql.SQLException;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** Lowers the timeout the way the application sets it, so that the test is quick. */
@DatabaseTest
@TestPropertySource(properties = "spring.datasource.hikari.data-source-properties.options=-c statement_timeout=1s")
class StatementTimeoutIT {

    private static final String QUERY_CANCELLED = "57014";

    @Autowired
    private JdbcClient jdbc;

    @Test
    void statementOverTheTimeoutIsCancelled() {
        assertThatThrownBy(() -> jdbc.sql("select pg_sleep(5)").query().singleRow())
                .rootCause()
                .hasMessageContaining("statement timeout")
                .asInstanceOf(InstanceOfAssertFactories.throwable(SQLException.class))
                .extracting(SQLException::getSQLState)
                .isEqualTo(QUERY_CANCELLED);
    }
}
