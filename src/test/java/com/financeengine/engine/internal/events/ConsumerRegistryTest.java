package com.financeengine.engine.internal.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.internal.events.RelayFixture.Recorder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ConsumerRegistryTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(ConsumerRegistry.class)
            .withBean("one", Recorder.class, () -> new Recorder("test.same"));

    @Test
    void duplicateConsumerNamesStopStartup() {
        context.withBean("two", Recorder.class, () -> new Recorder("test.same", "test.other", 2))
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("test.same"));
    }

    @Test
    void differentNamesMayShareAnEvent() {
        context.withBean("two", Recorder.class, () -> new Recorder("test.different"))
                .run(started -> assertThat(started).hasNotFailed());
    }
}
