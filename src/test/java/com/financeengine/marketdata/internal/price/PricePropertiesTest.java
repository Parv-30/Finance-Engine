package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PricePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Bind.class);

    @Test
    void hasDefaultsWithoutAnySetting() {
        runner.run(context -> {
            PriceProperties price = context.getBean(PriceProperties.class);
            assertThat(price.inboxDir()).isEqualTo(Path.of("data/prices/inbox"));
            assertThat(price.jumpPercent()).isEqualByComparingTo(new BigDecimal("40"));
            assertThat(price.zone().getId()).isEqualTo("Asia/Kolkata");
        });
    }

    @Test
    void aJumpPercentOfZeroStopsStartup() {
        runner.withPropertyValues("finance.marketdata.price.jump-percent=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PriceProperties.class)
    static class Bind {
    }
}
