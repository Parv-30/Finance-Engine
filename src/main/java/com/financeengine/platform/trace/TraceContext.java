package com.financeengine.platform.trace;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.slf4j.MDC;

/** The trace ID in the log context of the current thread. */
public final class TraceContext {

    static final String KEY = "traceId";

    private TraceContext() {
    }

    public static Optional<String> currentId() {
        return Optional.ofNullable(MDC.get(KEY));
    }

    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** Runs the block with the ID in its log lines, then puts back whatever was there. */
    public static void runWith(String traceId, Runnable block) {
        String previous = MDC.get(KEY);
        MDC.put(KEY, traceId);
        try {
            block.run();
        } finally {
            restore(previous);
        }
    }

    /** As {@link #runWith}, for a block that returns a value or throws a checked exception. */
    public static <T> T callWith(String traceId, Callable<T> block) throws Exception {
        String previous = MDC.get(KEY);
        MDC.put(KEY, traceId);
        try {
            return block.call();
        } finally {
            restore(previous);
        }
    }

    private static void restore(String previous) {
        if (previous == null) {
            MDC.remove(KEY);
        } else {
            MDC.put(KEY, previous);
        }
    }
}
