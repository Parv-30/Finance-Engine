package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A read as version 1 sends it. */
record ReadResponse(UUID id, UUID documentId, LocalDate periodEnd, Basis basis, Pages pages, ReadStatus status,
        List<String> problems, String readerVersion, UUID runId, Instant createdAt, UUID statementId) {

    record Pages(List<Integer> balanceSheet, List<Integer> profitAndLoss) {

        static Pages of(ReadPages pages) {
            return pages == null ? null : new Pages(pages.balanceSheet(), pages.profitAndLoss());
        }
    }

    static ReadResponse of(ReadRecord read) {
        return new ReadResponse(read.id(), read.documentId(), read.periodEnd(), read.basis(), Pages.of(read.pages()),
                read.status(), read.problems(), read.readerVersion(), read.runId(), read.createdAt(),
                read.statementId());
    }
}
