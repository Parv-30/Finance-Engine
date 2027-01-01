package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.FileSystemResource;

class NavPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(NavProperties.class)
    static class Settings {
    }

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withUserConfiguration(Settings.class)
            .withPropertyValues(
                    "finance.marketdata.nav.latest-url=http://127.0.0.1:1/latest",
                    "finance.marketdata.nav.history-url=http://127.0.0.1:1/history");

    // Bound from these two values alone, so that nothing set on this computer counts.
    @Test
    void theDefaultsAreThoseOfTheRfcWithTheScheduleOn() {
        var given = new MapConfigurationPropertySource(Map.of(
                "finance.marketdata.nav.latest-url", "http://127.0.0.1:1/latest",
                "finance.marketdata.nav.history-url", "http://127.0.0.1:1/history"));

        NavProperties nav = new Binder(given).bind("finance.marketdata.nav", NavProperties.class).get();

        assertThat(nav.scheduleEnabled()).isTrue();
        assertThat(nav.historyEnabled()).isTrue();
        assertThat(nav.zone()).isEqualTo(ZoneId.of("Asia/Kolkata"));
        assertThat(nav.cacheDir()).isEqualTo(Path.of("data", "nav"));
        assertThat(nav.maxBytes()).isEqualTo(60L * 1024 * 1024);
        assertThat(nav.minRows()).isEqualTo(10_000);
        assertThat(nav.maxHeldPercent()).isEqualByComparingTo(new BigDecimal("5"));
        assertThat(nav.overlapDays()).isEqualTo(7);
        assertThat(nav.maxRangeDays()).isEqualTo(31);
        assertThat(nav.maxJumpPercent()).isEqualByComparingTo(new BigDecimal("25"));
        assertThat(nav.jumpMaxGapDays()).isEqualTo(30);
    }

    // Reads the file only, so nothing is contacted.
    @Test
    void theApplicationsFileHasTheScheduleOnAndThePublishersAddresses() throws IOException {
        var sources = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("application", new FileSystemResource("src/main/resources/application.yml"))
                .forEach(sources::addLast);
        var file = new PropertySourcesPropertyResolver(sources);

        assertThat(file.getProperty("finance.marketdata.nav.schedule-enabled", Boolean.class)).isTrue();
        assertThat(file.getProperty("finance.marketdata.nav.latest-url", URI.class).getScheme())
                .isEqualTo("https");
        assertThat(file.getProperty("finance.marketdata.nav.history-url", URI.class).getScheme())
                .isEqualTo("https");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "latest-url=|latest-url",
            "latest-url=ftp://127.0.0.1/a|latest-url",
            "latest-url=/relative|latest-url",
            "history-url=http://127.0.0.1:1/h?x=1|history-url",
            "max-bytes=0|max-bytes",
            "min-rows=0|min-rows",
            "max-held-percent=-1|max-held-percent",
            "max-held-percent=101|max-held-percent",
            "overlap-days=-1|overlap-days",
            "max-range-days=32|max-range-days",
            "max-range-days=8|max-range-days",
            "max-jump-percent=0|max-jump-percent",
            "jump-max-gap-days=-1|jump-max-gap-days",
            "zone=|zone"})
    void aBadValueStopsStartupNamingTheProperty(String setting, String property) {
        application.withPropertyValues("finance.marketdata.nav." + setting).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("finance.marketdata.nav")
                    .hasStackTraceContaining(property);
        });
    }

    @ParameterizedTest
    @CsvSource({
        "https://publisher.example/h, 119s",
        "https://publisher.example/h, 0s",
        "http://127.example.org/h, 1s",
        "http://localhost.example.org/h, 1s",
        "http://10.0.0.1/h, 1s"})
    void aPublishersServerIsAskedNoOftenerThanEveryTwoMinutes(String url, String gap) {
        application.withPropertyValues("finance.marketdata.nav.history-url=" + url,
                "finance.marketdata.nav.backfill-gap=" + gap).run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("backfill-gap");
                });
    }

    @ParameterizedTest
    @CsvSource({
        "https://publisher.example/h, 2m",
        "http://127.0.0.1:1/h, 1s",
        "http://localhost:1/h, 1s",
        "'http://[::1]:1/h', 1s"})
    void aShorterGapIsOnlyForThisComputer(String url, String gap) {
        application.withPropertyValues("finance.marketdata.nav.history-url=" + url,
                "finance.marketdata.nav.backfill-gap=" + gap).run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void aDownloadAndTheOnlineCheckEndWellInsideTheStepTimeout() {
        Duration onlineCheck = Duration.ofSeconds(5);

        assertThat(NavConfiguration.DOWNLOAD_DEADLINE.plus(onlineCheck))
                .isLessThanOrEqualTo(NavCollectionWorkflow.STEP_TIMEOUT.minusSeconds(30));
    }
}
