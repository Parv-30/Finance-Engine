package com.financeengine.engine.killtest;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.support.ChildMain;
import java.sql.SQLException;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The application with one more consumer, whose handler writes a row and, when told to, then waits
 * without returning. Nothing here is a component, so no other application sees it.
 */
final class RelayKillTestMain {

    static final String EVENT_TYPE = "test.effect-wanted";
    static final String CONSUMER = "test.kill-consumer";
    static final String PROCESS_NAME = "finance.test.kill.process";
    static final String WAITS = "finance.test.kill.waits";
    static final String WRITE_RAN = "killtest: the handler's write ran";

    private RelayKillTestMain() {
    }

    public static void main(String[] args) throws SQLException {
        ApplicationContextInitializer<GenericApplicationContext> consumer = context -> context.registerBean(
                "killTestConsumer", EventHandler.class, () -> consumer(context));
        ChildMain.run(args, consumer);
    }

    private static EventHandler consumer(GenericApplicationContext context) {
        return new EventHandler() {
            @Override
            public String consumerName() {
                return CONSUMER;
            }

            @Override
            public String eventType() {
                return EVENT_TYPE;
            }

            @Override
            public int eventVersion() {
                return 1;
            }

            @Override
            public void handle(Event event) {
                write(context, event);
            }
        };
    }

    private static void write(GenericApplicationContext context, Event event) {
        context.getBean(JdbcClient.class)
                .sql("insert into engine.killtest_effect (event_id, process) values (?, ?)")
                .params(event.id(), context.getEnvironment().getRequiredProperty(PROCESS_NAME))
                .update();
        if (context.getEnvironment().getRequiredProperty(WAITS, Boolean.class)) {
            System.out.println(WRITE_RAN);
            try {
                // Never released: the test kills the process here.
                ChildMain.awaitRelease();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
