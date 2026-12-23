package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.HeldRow;
import java.time.Instant;

record HeldNavResponse(long id, String reason, String fileSha256, int lineNumber, String rawLine, Instant heldAt,
        String resolution, boolean acceptable) {

    static HeldNavResponse of(HeldRow held) {
        return new HeldNavResponse(held.id(), held.reason(), held.fileSha256(), held.lineNumber(), held.rawLine(),
                held.heldAt(), held.resolution() == null ? null : held.resolution().name(), held.acceptable());
    }
}
