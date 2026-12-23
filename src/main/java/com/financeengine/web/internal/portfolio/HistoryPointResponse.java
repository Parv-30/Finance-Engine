package com.financeengine.web.internal.portfolio;

import static com.financeengine.web.internal.portfolio.Decimals.text;

import com.financeengine.portfolio.api.HistoryPoint;
import java.time.LocalDate;

record HistoryPointResponse(LocalDate date, String invested, String value) {

    static HistoryPointResponse of(HistoryPoint point) {
        return new HistoryPointResponse(point.date(), text(point.invested()), text(point.value()));
    }
}
