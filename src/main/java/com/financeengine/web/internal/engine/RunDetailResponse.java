package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.RunDetail;
import java.util.List;

record RunDetailResponse(RunResponse run, List<StepResponse> steps) {

    static RunDetailResponse of(RunDetail detail) {
        return new RunDetailResponse(RunResponse.of(detail.run()),
                detail.steps().stream().map(StepResponse::of).toList());
    }
}
