package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.CorporateAction;
import java.time.Instant;
import java.time.LocalDate;

record CorporateActionResponse(long id, String isin, LocalDate exDate, ActionKind kind, String ratioFrom,
        String ratioTo, String newIsin, String factor, String sourceUrl, Instant recordedAt, Instant cancelledAt) {

    static CorporateActionResponse of(CorporateAction action) {
        return new CorporateActionResponse(action.id(), action.isin(), action.exDate(), action.kind(),
                Decimals.text(action.ratioFrom()), Decimals.text(action.ratioTo()), action.newIsin(),
                Decimals.text(action.factor()), action.sourceUrl(), action.recordedAt(), action.cancelledAt());
    }
}
