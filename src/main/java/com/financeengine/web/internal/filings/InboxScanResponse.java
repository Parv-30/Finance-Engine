package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.InboxReport;
import java.util.List;

record InboxScanResponse(int added, int alreadyStored, List<Refused> refused) {

    record Refused(String file, String reason) {
    }

    static InboxScanResponse of(InboxReport report) {
        return new InboxScanResponse(report.added(), report.alreadyStored(),
                report.refused().stream().map(one -> new Refused(one.file(), one.reason())).toList());
    }
}
