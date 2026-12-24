package com.financeengine.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

class AiPropertiesTest {

    @Test
    void theShippedSettingsLeaveTheModelOff() throws IOException {
        AiProperties properties = shipped("NVIDIA_API_KEY", "");

        assertThat(properties).isEqualTo(new AiProperties(false, "nvidia/nemotron-3.5-lightning-30b-a3b", "",
                URI.create("https://integrate.api.nvidia.com/v1"), 10, 100, 60_000, 4_000, Duration.ofSeconds(120)));
        assertThat(properties.configured()).isFalse();
    }

    @Test
    void theKeyComesFromItsOwnVariableAndIsNotShown() throws IOException {
        AiProperties properties = shipped("NVIDIA_API_KEY", "made-up-key");

        assertThat(properties.apiKey()).isEqualTo("made-up-key");
        assertThat(properties.toString()).doesNotContain("made-up-key");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://integrate.api.nvidia.com/v1", "http://127.0.0.1:5000/v1", "http://[::1]:5000/v1"})
    void acceptsTheServiceOverHttpsAndThisComputer(String url) {
        assertThat(withUrl(url)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://integrate.api.nvidia.com/v1",
        "https://integrate.api.nvidia.com.example.org/v1",
        "https://example.org/v1",
        "https://integrate.api.nvidia.com:8443/v1",
        "https://user@integrate.api.nvidia.com/v1",
        "https://integrate.api.nvidia.com/v1?to=elsewhere",
        "file:///tmp/model",
        "integrate.api.nvidia.com/v1"})
    void refusesToSendTheKeyAnywhereElse(String url) {
        assertThat(withUrl(url)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finance.ai.base-url");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:5000/v1", "https://[::1]:5000/v1"})
    void theRunningApplicationDoesNotSendTheKeyToThisComputer(String url) {
        assertThat(catchThrowable(() -> bean(true, url))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finance.ai.base-url");
        // With the model off nothing is sent, and the test settings point here.
        assertThat(catchThrowable(() -> bean(false, url))).isNull();
    }

    @Test
    void theRunningApplicationAcceptsTheService() {
        assertThat(catchThrowable(() -> bean(true, "https://integrate.api.nvidia.com/v1"))).isNull();
    }

    private static void bean(boolean enabled, String url) {
        AiProperties properties = new AiProperties(enabled, "made-up/model", "made-up-key",
                URI.create(url), 1, 1, 1, 1, Duration.ofSeconds(1));
        new AiConfiguration().languageModel(properties, null, null, Clock.systemUTC());
    }

    @Test
    void refusesLimitsThatAreNotPositive() {
        for (int[] limits : List.of(new int[] {0, 1, 1, 1}, new int[] {1, 0, 1, 1},
                new int[] {1, 1, 0, 1}, new int[] {1, 1, 1, 0})) {
            assertThat(catchThrowable(() -> new AiProperties(false, "", "",
                    URI.create("http://127.0.0.1:1/v1"), limits[0], limits[1], limits[2], limits[3],
                    Duration.ofSeconds(1)))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static Throwable withUrl(String url) {
        return catchThrowable(() -> new AiProperties(false, "", "",
                URI.create(url), 1, 1, 1, 1, Duration.ofSeconds(1)));
    }

    /** The main file only: neither the test settings nor a .env file takes part. */
    private static AiProperties shipped(String variable, String value) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new MapPropertySource("variables",
                Map.of(variable, value)));
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("main", new FileSystemResource("src/main/resources/application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
        return Binder.get(environment).bindOrCreate("finance.ai", AiProperties.class);
    }
}
