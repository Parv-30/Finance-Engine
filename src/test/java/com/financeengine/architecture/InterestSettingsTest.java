package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

/** The settings of RFC 0008 as shipped. Paths are relative to the project root. */
class InterestSettingsTest {

    @Test
    void theGraphAndTheModelHintAreOffByDefault() {
        Properties settings = shippedSettings();

        assertThat(settings.get("finance.interests.graph.enabled")).isEqualTo(false);
        assertThat(settings.get("finance.interests.model-hint-enabled")).isEqualTo(false);
        assertThat(settings.get("finance.interests.graph.uri")).isEqualTo("bolt://127.0.0.1:7687");
        assertThat(settings.get("finance.interests.half-life-days")).isEqualTo(45);
    }

    @Test
    void theGraphPasswordComesOnlyFromTheEnvironment() throws IOException {
        assertThat(shippedSettings().get("finance.interests.graph.password")).isEqualTo("${NEO4J_PASSWORD:}");
        assertThat(Files.readAllLines(Path.of(".env.example"))).contains("NEO4J_PASSWORD=");
    }

    private static Properties shippedSettings() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yml"));
        return yaml.getObject();
    }
}
