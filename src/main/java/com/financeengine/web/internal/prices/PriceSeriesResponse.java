package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.PriceSeries;
import java.time.LocalDate;
import java.util.List;

/** Original and adjusted closes; a null adjusted close cannot be worked out. */
record PriceSeriesResponse(List<Point> points, List<LocalDate> breakDates, List<LocalDate> suspectDates) {

    record Point(LocalDate date, String close, String adjustedClose) {
    }

    static PriceSeriesResponse of(PriceSeries series) {
        return new PriceSeriesResponse(series.points().stream()
                .map(point -> new Point(point.date(), Decimals.text(point.close()),
                        Decimals.text(point.adjustedClose())))
                .toList(), series.breakDates(), series.suspectDates());
    }
}
