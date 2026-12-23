package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.HeldNav;
import java.time.Instant;

record HeldNavResponse(String reason, String fileSha256, int lineNumber, String rawLine, Instant heldAt) {

    static HeldNavResponse of(HeldNav held) {
        return new HeldNavResponse(held.reason(), held.fileSha256(), held.lineNumber(), held.rawLine(),
                held.heldAt());
    }
}
