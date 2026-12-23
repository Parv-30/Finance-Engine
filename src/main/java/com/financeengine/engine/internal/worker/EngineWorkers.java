package com.financeengine.engine.internal.worker;

import com.financeengine.engine.internal.config.EngineProperties;
import com.financeengine.engine.internal.config.LeaseProperties;
import com.financeengine.engine.internal.config.WorkerProperties;
import com.financeengine.engine.internal.run.LeaseRecovery;
import com.financeengine.engine.internal.run.LeaseTerms;
import com.financeengine.engine.internal.run.ShutdownSignal;
import com.financeengine.engine.internal.run.StepRunner;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * The worker loops and the recovery loop. Both are off when the workers are switched off.
 *
 * <p>Stopping claims nothing more, waits for the running steps and then interrupts those left,
 * which lease expiry recovers.
 */
@Component
class EngineWorkers implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(EngineWorkers.class);

    private static final Duration GRACE = Duration.ofSeconds(25);
    // Within Spring's 30 second limit for a shutdown phase, together with the grace.
    private static final Duration SETTLE = Duration.ofSeconds(4);
    private static final Duration LONGEST_PAUSE = Duration.ofSeconds(30);

    private final StepRunner runner;
    private final LeaseRecovery recovery;
    private final WorkerProperties workers;
    private final LeaseTerms lease;
    private final Duration recoveryInterval;
    private final Duration grace;

    private final List<Thread> threads = new ArrayList<>();
    private CountDownLatch stopping;
    private ShutdownSignal shutdown;
    private volatile boolean running;

    @Autowired
    EngineWorkers(StepRunner runner, LeaseRecovery recovery, WorkerProperties workers, LeaseProperties lease,
            EngineProperties engine) {
        this(runner, recovery, workers, lease, engine, GRACE);
    }

    EngineWorkers(StepRunner runner, LeaseRecovery recovery, WorkerProperties workers, LeaseProperties lease,
            EngineProperties engine, Duration grace) {
        this.runner = runner;
        this.recovery = recovery;
        this.workers = workers;
        this.lease = new LeaseTerms(lease.duration(), lease.heartbeat());
        this.recoveryInterval = engine.recoveryInterval();
        this.grace = grace;
    }

    @Override
    public synchronized void start() {
        if (running || !workers.enabled()) {
            return;
        }
        stopping = new CountDownLatch(1);
        shutdown = new ShutdownSignal();
        ShutdownSignal signal = shutdown;
        for (int i = 1; i <= workers.count(); i++) {
            String workerId = "worker-" + ProcessHandle.current().pid() + "-" + i;
            startLoop(workerId, workers.poll(), () -> runner.runNextStep(workerId, lease, signal));
        }
        startLoop("lease-recovery", recoveryInterval, () -> {
            recovery.recoverExpired();
            return false;
        });
        running = true;
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        stopping.countDown();
        if (!ended(grace)) {
            shutdown.abandonRunning();
            if (!ended(SETTLE)) {
                log.warn("Some engine loops have not ended; their steps are left to lease expiry");
            }
        }
        threads.clear();
        running = false;
    }

    // On its own thread, so that waiting does not hold up what else stops in this phase.
    @Override
    public void stop(Runnable callback) {
        Thread.ofPlatform().name("engine-stop").start(() -> {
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

    /** @param pass returns true if there may be more to do at once */
    private void startLoop(String name, Duration interval, BooleanSupplier pass) {
        CountDownLatch stop = stopping;
        threads.add(Thread.ofPlatform().daemon().name(name).start(() -> loop(stop, interval, pass)));
    }

    private void loop(CountDownLatch stop, Duration interval, BooleanSupplier pass) {
        int failures = 0;
        boolean more = false;
        while (!stoppedAfter(stop, more ? Duration.ZERO : pause(interval, failures))) {
            try {
                more = pass.getAsBoolean();
                failures = 0;
            } catch (RuntimeException | Error e) {
                // The loop must outlive a database that is down. Messages may hold data.
                more = false;
                failures++;
                log.error("Engine loop pass failed with {}", e.getClass().getName());
            }
        }
    }

    /** Doubles with each failure in a row, so that a database that is down is not hammered. */
    private static Duration pause(Duration interval, int failures) {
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

    private boolean ended(Duration within) {
        long deadline = System.nanoTime() + within.toNanos();
        try {
            for (Thread thread : threads) {
                thread.join(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return threads.stream().noneMatch(Thread::isAlive);
    }
}
