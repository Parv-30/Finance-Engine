package com.financeengine.engine.api;

import java.util.List;

public record RunDetail(RunSummary run, List<StepView> steps) {
}
