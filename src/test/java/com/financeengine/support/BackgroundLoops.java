package com.financeengine.support;

import java.sql.SQLException;
import java.util.List;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;

/** The application's background loops, held still while a test does something they would collide with. */
final class BackgroundLoops {

    interface Action {
        void run() throws SQLException;
    }

    private BackgroundLoops() {
    }

    /** Stopping waits for the pass in progress, so none is left holding a lock when the action runs. */
    static void pausedFor(ApplicationContext context, Action action) throws SQLException {
        List<SmartLifecycle> running = context.getBeansOfType(SmartLifecycle.class).values().stream()
                .filter(bean -> bean.getClass().getPackageName().startsWith("com.financeengine"))
                .filter(SmartLifecycle::isRunning)
                .toList();
        running.forEach(SmartLifecycle::stop);
        try {
            action.run();
        } finally {
            running.forEach(SmartLifecycle::start);
        }
    }
}
