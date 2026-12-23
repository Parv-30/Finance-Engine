package com.financeengine.platform.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class ClockConfigurationTest {

    @Test
    void providesOneUtcClockBean() {
        try (var context = new AnnotationConfigApplicationContext(ClockConfiguration.class)) {
            Clock clock = context.getBean(Clock.class);

            assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
        }
    }
}
