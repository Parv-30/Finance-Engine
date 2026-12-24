package com.financeengine.ai.api;

import java.time.Instant;

/**
 * @param configured whether the model is on and has a model name and a usable key
 * @param callsToday calls made since midnight UTC
 * @param pausedUntil when calls resume after repeated failures; null when not paused
 */
public record ModelState(boolean configured, String model, int callsToday,
        int dailyLimit, Instant pausedUntil) {
}
