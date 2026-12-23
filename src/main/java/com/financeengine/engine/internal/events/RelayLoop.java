package com.financeengine.engine.internal.events;

import com.financeengine.engine.internal.config.RelayProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * The one relay thread, unless it is switched off. Stopping waits for the delivery in progress; one
 * that does not end is left, and its transaction rolls back with the process.
 */
@Component
class RelayLoop implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(RelayLoop.class);

    // Within Spring's 30 second limit for a shutdown phase.
    private static final Duration GRACE = Duration.ofSeconds(25);
    private static final Duration LONGEST_PAUSE = Duration.ofSeconds(30);

    private final EventRelay relay;
    private final RelayProperties properties;

    private CountDownLatch stopping;
    private Thread thread;
    private volatile boolean running;

    RelayLoop(EventRelay relay, RelayProperties properties) {
        this.relay = relay;
        this.properties = properties;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.enabled()) {
            return;
        }
        CountDownLatch stop = new CountDownLatch(1);
        stopping = stop;
        thread = Thread.ofPlatform().daemon().name("event-relay").start(() -> loop(stop));
        running = true;
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        stopping.countDown();
        try {
            if (!thread.join(GRACE)) {
                log.warn("The event relay has not ended; it is left behind");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        running = false;
    }

    // On its own thread, so that waiting does not hold up what else stops in this phase.
    @Override
    public void stop(Runnable callback) {
        Thread.ofPlatform().name("relay-stop").start(() -> {
            try {
                stop();
            } finally {
                callback.run();
            }
        });
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop(CountDownLatch stop) {
        int failures = 0;
        boolean more = false;
        while (!stoppedAfter(stop, more ? Duration.ZERO : pauseAfter(failures))) {
            try {
                more = relay.runPass();
                failures = 0;
            } catch (RuntimeException | Error e) {
                // The loop must outlive a database that is down. Messages may hold data.
                more = false;
                failures++;
                log.error("Event relay pass failed with {}", e.getClass().getName());
            }
        }
    }

    /** Doubles with each failure in a row, so that a database that is down is not hammered. */
    private Duration pauseAfter(int failures) {
        Duration interval = properties.poll();
        Duration longest = interval.compareTo(LONGEST_PAUSE) > 0 ? interval : LONGEST_PAUSE;
        Duration pause = interval;
        for (int i = 0; i < failures && pause.compareTo(longest) < 0; i++) {
            pause = pause.multipliedBy(2);
        }
        return pause.compareTo(longest) > 0 ? longest : pause;
    }

    private static boolean stoppedAfter(CountDownLatch stop, Duration pause) {
        try {
            return stop.await(TimeUnit.NANOSECONDS.convert(pause), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }
}
