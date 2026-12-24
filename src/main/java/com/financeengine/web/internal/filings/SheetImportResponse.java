package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.SheetImportReport;
import java.util.List;

record SheetImportResponse(int added, int unchanged, int held, List<Rejected> rejected) {

    record Rejected(String file, List<String> problems) {
    }

    static SheetImportResponse of(SheetImportReport report) {
        return new SheetImportResponse(report.added(), report.unchanged(), report.held(),
                report.rejected().stream().map(one -> new Rejected(one.file(), one.problems())).toList());
    }
}
