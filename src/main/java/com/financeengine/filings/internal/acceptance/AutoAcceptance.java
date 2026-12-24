package com.financeengine.filings.internal.acceptance;

import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.Acceptance;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.StatementStore;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Accepts a held PDF statement only if every condition of RFC 0006 holds, and only for the reader
 * version the owner has switched on. Where the RFC leaves something open, the statement stays held.
 */
public class AutoAcceptance implements Acceptance {

    private static final int ANNUAL = 12;

    private final StatementStore store;
    private final String switchedOn;

    public AutoAcceptance(StatementStore store, String readerVersion) {
        this.store = store;
        this.switchedOn = readerVersion.strip();
    }

    @Override
    public boolean on(String readerVersion) {
        return !switchedOn.isEmpty() && switchedOn.equals(readerVersion);
    }

    @Override
    public List<String> unmet(ReportingKind kind, StatementRecord candidate, UUID readId) {
        return assess(kind, candidate, readId).unmet();
    }

    @Override
    public void judge(UUID companyId, ReportingKind kind) {
        if (switchedOn.isEmpty()) {
            return;
        }
        // One at a time: what is accepted is evidence for the next, and bars another of its year.
        boolean accepted = true;
        while (accepted) {
            accepted = store.statements(companyId).stream()
                    .filter(one -> one.origin() == StatementOrigin.PDF && one.status() == StatementStatus.HELD
                            && one.months() == ANNUAL)
                    .sorted(Comparator.comparing(StatementRecord::periodEnd)
                            .thenComparing(Comparator.comparingInt(StatementRecord::revision).reversed()))
                    .anyMatch(one -> accept(kind, one));
        }
    }

    private boolean accept(ReportingKind kind, StatementRecord candidate) {
        Optional<UUID> readId = store.readOf(candidate.id());
        // A statement read before readings were kept has nothing to be judged by: it stays held.
        if (readId.isEmpty() || store.readings(candidate.companyId()).stream()
                .noneMatch(one -> one.reading().readId().equals(readId.get()))) {
            return false;
        }
        Assessment assessment = assess(kind, candidate, readId.get());
        return assessment.unmet().isEmpty()
                && store.acceptByChecks(candidate.id(), String.join("\n", assessment.evidence()));
    }

    private Assessment assess(ReportingKind kind, StatementRecord candidate, UUID readId) {
        return new Judgement(store, switchedOn, kind, candidate, readId).assess();
    }

    static boolean pairs(DocumentKind one, DocumentKind other) {
        return one == DocumentKind.ANNUAL_REPORT && other == DocumentKind.FINANCIAL_RESULTS
                || one == DocumentKind.FINANCIAL_RESULTS && other == DocumentKind.ANNUAL_REPORT;
    }
}
