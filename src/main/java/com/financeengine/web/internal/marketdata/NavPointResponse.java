package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavPoint;
import java.time.LocalDate;

/** The price is a string, so that no reader of the JSON rounds it. */
record NavPointResponse(LocalDate date, String nav) {

    static NavPointResponse of(NavPoint point) {
        return new NavPointResponse(point.date(), point.nav().toPlainString());
    }
}
