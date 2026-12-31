package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** The alert thresholds the owner agreed to (RFC 0007). */
class AlertSettingsTest {

    @Test
    void applicationSettingsHoldTheAgreedThresholds() throws IOException {
        PropertySource<?> settings = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .getFirst();

        assertThat(settings.getProperty("finance.alerts.fund-fall-percent")).isEqualTo(10);
        assertThat(settings.getProperty("finance.alerts.share-fall-percent")).isEqualTo(20);
        assertThat(settings.getProperty("finance.alerts.fall-days")).isEqualTo(90);
        assertThat(settings.getProperty("finance.alerts.nav-stale-days")).isEqualTo(4);
        assertThat(settings.getProperty("finance.alerts.stuck-days")).isEqualTo(10);
    }
}
