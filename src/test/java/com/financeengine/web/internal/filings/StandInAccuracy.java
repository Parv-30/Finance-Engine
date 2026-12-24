package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Accuracy;
import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Item;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Answers with a made-up report, and counts how often it was asked. */
class StandInAccuracy implements Accuracy {

    int asked;
    RuntimeException failure;

    @Override
    public AccuracyReport report() {
        asked++;
        if (failure != null) {
            throw failure;
        }
        var counts = new AccuracyReport.Counts(3, 1, 2);
        return new AccuracyReport("7", "", 4, 5, List.of(new AccuracyReport.Version("7", 2, 1, 24, 11, 13, 1, 6,
                counts,
                List.of(new AccuracyReport.OfCompany(StandInFilings.ID, "Made", counts)),
                List.of(new AccuracyReport.OfItem(Item.EQUITY, counts)),
                List.of(new AccuracyReport.WrongFigure(StandInFilings.ID, "Made", LocalDate.of(2025, 3, 31),
                        Basis.STANDALONE, Item.EQUITY, new BigDecimal("2E+1"), new BigDecimal("1E+7"),
                        new BigDecimal("3E+8"), BigDecimal.ONE, StandInFilings.OTHER, 4, true)))));
    }
}
