package com.financeengine.marketdata.internal.nav.freshness;

import com.financeengine.marketdata.api.NavFreshness;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class NavFreshnessConfiguration {

    @Bean
    NavFreshness navFreshness(JdbcClient jdbc, Clock clock,
            @Value("${finance.marketdata.nav.zone:Asia/Kolkata}") ZoneId zone) {
        return new JdbcNavFreshness(() -> Optional.ofNullable(jdbc.sql("select max(nav_date) from marketdata.nav")
                .query((row, number) -> row.getObject(1, LocalDate.class))
                .list()
                .getFirst()), clock, zone);
    }
}
