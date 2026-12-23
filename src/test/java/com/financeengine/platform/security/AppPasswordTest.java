package com.financeengine.platform.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.FinanceEngineApplication;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;

class AppPasswordTest {

    /** Startup stops before a connection is made, so no database is needed. */
    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankPasswordStopsStartupNamingTheVariable(String blank) {
        assertThatThrownBy(() -> SpringApplication.run(FinanceEngineApplication.class,
                "--APP_PASSWORD=" + blank, "--DB_PASSWORD=never-used",
                "--spring.main.web-application-type=none"))
                .hasMessageContaining("APP_PASSWORD is blank or missing");
    }
}
