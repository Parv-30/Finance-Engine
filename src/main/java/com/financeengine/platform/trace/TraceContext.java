package com.financeengine.platform.trace;

import org.slf4j.MDC;

/** The trace ID in the log context of the current thread. */
public final class TraceContext {

    static final String KEY = "traceId";

    private TraceContext() {
    }

    /** Runs the block with the ID in its log lines, then puts back whatever was there. */
    public static void runWith(String traceId, Runnable block) {
        String previous = MDC.get(KEY);
        MDC.put(KEY, traceId);
        try {
            block.run();
        } finally {
            if (previous == null) {
                MDC.remove(KEY);
            } else {
                MDC.put(KEY, previous);
            }
        }
    }
}
