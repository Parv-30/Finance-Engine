package com.financeengine.web.internal.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.FileSystemResource;

/** The port the application listens on, and the one the script looks for it on. */
class LocalPortTest {

    @Test
    void theApplicationListensOn8090() throws IOException {
        assertThat(port(Map.of())).isEqualTo("8090");
    }

    @Test
    void serverPortChangesIt() throws IOException {
        assertThat(port(Map.of("SERVER_PORT", "9000"))).isEqualTo("9000");
    }

    @Test
    void theScriptLooksThereByDefault() throws IOException {
        assertThat(Files.readString(Path.of("scripts", "engine.ps1"))).contains("[int] $Port = 8090");
    }

    // Read from the file alone, so that nothing set on this computer counts.
    private static String port(Map<String, Object> variables) throws IOException {
        var sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("variables", variables));
        new YamlPropertySourceLoader()
                .load("application", new FileSystemResource("src/main/resources/application.yml"))
                .forEach(sources::addLast);
        return new PropertySourcesPropertyResolver(sources).getProperty("server.port");
    }
}
