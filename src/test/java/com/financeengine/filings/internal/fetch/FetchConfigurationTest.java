package com.financeengine.filings.internal.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.platform.time.ClockConfiguration;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.util.unit.DataSize;

class FetchConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Beans.class)
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Import({ClockConfiguration.class, FetchConfiguration.class})
    static class Beans {
    }

    @Test
    void isSwitchedOffAndCarefulUnlessToldOtherwise() {
        context.run(started -> {
            assertThat(started).hasSingleBean(Fetcher.class);
            FilingsProperties properties = started.getBean(FilingsProperties.class);
            assertThat(properties.scrapeEnabled()).isFalse();
            assertThat(properties.requestGap()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.maxRequestsPerRun()).isEqualTo(6);
            assertThat(properties.maxBytes()).isEqualTo(DataSize.ofMegabytes(80));
            assertThat(properties.userAgentContact()).isEmpty();
            assertThat(properties.dataDir()).isEqualTo(Path.of("data/filings"));
            // Filled in by the build from the version in the POM.
            assertThat(properties.agentVersion()).matches("[0-9]+\\.[0-9]+\\.[0-9]+(-SNAPSHOT)?");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "request-gap=4s",
        "request-gap=-10s",
        "max-requests-per-run=0",
        "max-requests-per-run=7",
        "max-bytes=0",
        "max-bytes=81MB",
        "user-agent-contact=me) Mozilla/5.0 (",
        "user-agent-contact=a\\nCookie: b",
        "agent-version=1 2"
    })
    void doesNotStartWithABadValue(String setting) {
        context.withPropertyValues("finance.filings." + setting.replace("\\n", "\n"))
                .run(started -> assertThat(started).hasFailed());
    }

    @Test
    void acceptsTheShortestGapAndContactDetails() {
        context.withPropertyValues("finance.filings.request-gap=5s",
                        "finance.filings.user-agent-contact=owner@mail.example")
                .run(started -> assertThat(started).hasNotFailed());
    }
}
