package com.financeengine.interests.internal.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.financeengine.interests.api.GraphAdmin;
import com.financeengine.interests.api.GraphOffException;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.internal.learn.GraphStatusSource;
import com.financeengine.interests.internal.suggest.GraphPaths;
import com.financeengine.interests.internal.topics.ItemTopics;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.time.Clock;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.simple.JdbcClient;

class GraphConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(GraphConfiguration.class)
            .withBean(TopicCatalogue.class, TopicCatalogue::load)
            .withBean(ItemTopics.class, () -> mock(ItemTopics.class))
            .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
            .withBean(Clock.class, Clock::systemUTC);

    private void assertOff(String... properties) {
        context.withPropertyValues(properties).run(run -> {
            assertThat(run.getBean(GraphPaths.class).paths(Set.of("banking"))).isEmpty();
            assertThat(run.getBean(GraphStatusSource.class).status().state()).isEqualTo(GraphState.OFF);
            assertThatThrownBy(run.getBean(GraphAdmin.class)::rebuild).isInstanceOf(GraphOffException.class);
        });
    }

    @Test
    void offByDefault() {
        assertOff();
    }

    @Test
    void offWithoutAPasswordEvenWhenEnabled() {
        assertOff("finance.interests.graph.enabled=true", "finance.interests.graph.password= ");
    }

    @Test
    void offWhenNotEnabledEvenWithAPassword() {
        assertOff("finance.interests.graph.password=made-up");
    }

    @Test
    void onButNotReachableStartsAndSaysSo() {
        context.withPropertyValues("finance.interests.graph.enabled=true",
                        "finance.interests.graph.password=made-up", "finance.interests.graph.uri=bolt://127.0.0.1:1")
                .run(run -> {
                    assertThat(run).hasNotFailed();
                    assertThat(run.getBean(GraphStatusSource.class).status().state())
                            .isIn(GraphState.BEHIND, GraphState.UNAVAILABLE);
                    assertThat(run.getBean(GraphPaths.class).paths(Set.of("banking"))).isEmpty();
                    run.getBean(GraphAdmin.class).rebuild();
                });
    }

    @Test
    void theTestSettingsForceItOff() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/test/resources/config/application.yml"));

        assertThat(yaml.getObject())
                .containsEntry("finance.interests.graph.enabled", false)
                .containsEntry("finance.interests.graph.password", "");
    }
}
