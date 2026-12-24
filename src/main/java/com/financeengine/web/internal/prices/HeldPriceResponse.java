package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.HeldPrice;
import java.time.Instant;

record HeldPriceResponse(long id, String reason, String fileSha256, String fileName, int lineNumber,
        String rawLine, Instant heldAt, String resolution, boolean acceptable) {

    static HeldPriceResponse of(HeldPrice held) {
        return new HeldPriceResponse(held.id(), held.reason(), held.fileSha256(), held.fileName(), held.lineNumber(),
                held.rawLine(), held.heldAt(), held.resolution() == null ? null : held.resolution().name(),
                held.acceptable());
    }
}
