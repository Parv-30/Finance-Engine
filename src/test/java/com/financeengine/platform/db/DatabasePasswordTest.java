package com.financeengine.platform.db;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.FinanceEngineApplication;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;

class DatabasePasswordTest {

    /** Startup stops before a connection is made, so no database is needed. */
    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankPasswordStopsStartupNamingTheVariable(String blank) {
        assertThatThrownBy(() -> SpringApplication.run(FinanceEngineApplication.class,
                "--DB_PASSWORD=" + blank, "--spring.main.web-application-type=none"))
                .hasMessageContaining("DB_PASSWORD is blank or missing");
    }
}
