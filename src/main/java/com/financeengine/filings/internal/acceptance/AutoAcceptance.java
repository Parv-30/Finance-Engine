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
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Accepts a held PDF statement only if every condition of RFC 0006 holds, and only for the reader
 * version the owner has switched on. Where the RFC leaves something open, the statement stays held.
 */
public class AutoAcceptance implements Acceptance {

    private static final int ANNUAL = 12;

    static final String INSURER = "insurers are not accepted automatically";
    static final String PAGES_GIVEN = "the pages were given, so their basis is not confirmed";
    static final String NOT_CLEAN = "the reader reported a problem";
    static final String NOT_AGREED = "the two readings did not agree on every figure";
    static final String CHECK_FAILED = "a statement check does not pass";
    static final String YEAR_ACCEPTED = "a statement of this year is already accepted";
    static final String YEAR_REJECTED = "the owner has rejected a statement of this year";
    static final String NEWER_READING = "a newer reading of this file exists";

    /**
     * Unmet conditions that cast no doubt on a figure by themselves: the reader's problems and the
     * failed checks that some of them stand for are reported on their own.
     */
    private static final Set<String> NO_DOUBT = Set.of(INSURER, PAGES_GIVEN, NOT_CLEAN, NOT_AGREED, CHECK_FAILED,
            YEAR_ACCEPTED, NEWER_READING);
    private static final Pattern NO_EVIDENCE = Pattern.compile(
            "[a-z_]+ has no second witness|the previous year column of [a-z_]+ is not confirmed");

    /** Whether an unmet condition only says what is missing for acceptance, not that a figure is doubtful. */
    public static boolean castsNoDoubt(String unmet) {
        return NO_DOUBT.contains(unmet) || NO_EVIDENCE.matcher(unmet).matches();
    }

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
