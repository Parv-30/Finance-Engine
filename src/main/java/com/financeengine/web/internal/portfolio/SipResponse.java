package com.financeengine.web.internal.portfolio;

import static com.financeengine.web.internal.portfolio.Decimals.text;

import com.financeengine.portfolio.api.Sip;
import java.time.LocalDate;
import java.util.UUID;

record SipResponse(UUID id, int schemeCode, String amount, int dayOfMonth, LocalDate startDate,
        LocalDate endDate) {

    static SipResponse of(Sip sip) {
        return new SipResponse(sip.id(), sip.schemeCode(), text(sip.amount()), sip.dayOfMonth(), sip.startDate(),
                sip.endDate());
    }
}
