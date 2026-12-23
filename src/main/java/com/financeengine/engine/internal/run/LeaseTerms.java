package com.financeengine.engine.internal.run;

import java.time.Duration;

/**
 * @param duration how long a claim or a heartbeat holds the step
 * @param heartbeat how often the lease is extended while the handler runs
 */
public record LeaseTerms(Duration duration, Duration heartbeat) {
}
