package com.financeengine.engine.api;

import java.time.Duration;

public record StepDefinition(String name, StepHandler handler, RetryPolicy retry, Duration timeout) {
}
