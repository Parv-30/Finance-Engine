package com.financeengine.research.api;

import java.time.Instant;

/**
 * Whether the model that writes explanations can be asked, for those who may not use it.
 *
 * @param configured whether it is on and set up
 * @param callsToday calls made since midnight UTC
 * @param pausedUntil when calls resume after repeated failures; null when not paused
 */
public record AnalysisState(boolean configured, String model, int callsToday, int dailyLimit,
        Instant pausedUntil) {
}
