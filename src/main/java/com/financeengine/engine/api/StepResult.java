package com.financeengine.engine.api;

import java.util.List;
import java.util.Objects;

/**
 * @param outputJson the next step's input; {@code {}} when there is nothing to pass on
 * @param writes the step's database changes, run inside the engine's completion transaction
 */
public record StepResult(String outputJson, List<NewEvent> events, Runnable writes) {

    public StepResult {
        Objects.requireNonNull(outputJson, "outputJson");
        events = List.copyOf(events);
        Objects.requireNonNull(writes, "writes");
    }
}
