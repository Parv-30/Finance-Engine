package com.financeengine.engine.internal.schedule;

import com.financeengine.engine.internal.config.SchedulerProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Ticks the scheduler at startup and then at every interval, unless it is switched off. */
@Component
class SchedulerLoop implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SchedulerLoop.class);

    // Within Spring's 30 second limit for a shutdown phase.
    private static final Duration GRACE = Duration.ofSeconds(25);
    private static final Duration LONGEST_PAUSE = Duration.ofSeconds(30);

    private final DailyScheduler scheduler;
    private final SchedulerProperties properties;

    private CountDownLatch stopping;
    private Thread thread;
    private volatile boolean running;

    SchedulerLoop(DailyScheduler scheduler, SchedulerProperties properties) {
        this.scheduler = scheduler;
        this.properties = properties;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.enabled()) {
            return;
        }
        CountDownLatch stop = new CountDownLatch(1);
        stopping = stop;
        thread = Thread.ofPlatform().daemon().name("daily-scheduler").start(() -> loop(stop));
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
                log.warn("The scheduler has not ended; it is left behind");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        running = false;
    }

    // On its own thread, so that waiting does not hold up what else stops in this phase.
    @Override
    public void stop(Runnable callback) {
        Thread.ofPlatform().name("scheduler-stop").start(() -> {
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
        Duration pause = Duration.ZERO;
        while (!stoppedAfter(stop, pause)) {
            try {
                scheduler.tick();
                failures = 0;
            } catch (RuntimeException | Error e) {
                // The loop must outlive a database that is down. Messages may hold data.
                failures++;
                log.error("Scheduler tick failed with {}", e.getClass().getName());
            }
            pause = pauseAfter(failures);
        }
    }

    /** Doubles with each failure in a row, so that a database that is down is not hammered. */
    private Duration pauseAfter(int failures) {
        Duration interval = properties.tick();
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
