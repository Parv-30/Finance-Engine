package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.ReadStarted;
import java.util.UUID;

record StartedReadResponse(UUID readId, UUID runId) {

    static StartedReadResponse of(ReadStarted started) {
        return new StartedReadResponse(started.readId(), started.runId());
    }
}
