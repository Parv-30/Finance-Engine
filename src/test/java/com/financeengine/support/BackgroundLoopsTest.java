package com.financeengine.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.support.GenericApplicationContext;

class BackgroundLoopsTest {

    private static final class Loop implements SmartLifecycle {

        private boolean running;
        private final boolean enabled;
        private int starts;

        Loop(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public void start() {
            starts++;
            running = enabled;
        }

        @Override
        public void stop() {
            running = false;
        }

        @Override
        public boolean isRunning() {
            return running;
        }
    }

    private static GenericApplicationContext contextWith(SmartLifecycle bean) {
        GenericApplicationContext context = new GenericApplicationContext();
        context.registerBean("loop", SmartLifecycle.class, () -> bean);
        context.refresh();
        return context;
    }

    @Test
    void aRunningLoopIsStoppedForTheActionAndStartedAgain() throws SQLException {
        Loop loop = new Loop(true);
        try (GenericApplicationContext context = contextWith(loop)) {
            BackgroundLoops.pausedFor(context, () -> assertThat(loop.isRunning()).isFalse());

            assertThat(loop.isRunning()).isTrue();
        }
    }

    @Test
    void aLoopIsStartedAgainWhenTheActionFails() {
        Loop loop = new Loop(true);
        try (GenericApplicationContext context = contextWith(loop)) {
            assertThatThrownBy(() -> BackgroundLoops.pausedFor(context, () -> {
                throw new SQLException("made-up");
            })).isInstanceOf(SQLException.class);

            assertThat(loop.isRunning()).isTrue();
        }
    }

    @Test
    void aLoopThatWasNotRunningIsNotStarted() throws SQLException {
        Loop loop = new Loop(false);
        try (GenericApplicationContext context = contextWith(loop)) {
            BackgroundLoops.pausedFor(context, () -> { });

            assertThat(loop.starts).isEqualTo(1);
        }
    }

    /** Stopping the web server would move it to another port. */
    @Test
    void whatIsNotTheApplicationsOwnIsLeftRunning() throws SQLException {
        SmartLifecycle server = mock(SmartLifecycle.class);
        when(server.isRunning()).thenReturn(true);
        try (GenericApplicationContext context = contextWith(server)) {
            BackgroundLoops.pausedFor(context, () -> { });

            verify(server, never()).stop();
        }
    }
}
