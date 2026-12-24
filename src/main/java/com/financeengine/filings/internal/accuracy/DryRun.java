package com.financeengine.filings.internal.accuracy;

import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.ReadEvidence;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.StatementStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The acceptance rule asked about one reading, with chosen evidence. Nothing is written. */
class DryRun {

    private static final int ANNUAL = 12;
    private static final String CURRENCY = "INR";

    private final StatementStore store;
    private final ReportingKind kind;
    private final ReadEvidence own;
    private final StatementRecord candidate;

    DryRun(StatementStore store, ReportingKind kind, Company company, ReadRecord read, ReadEvidence own) {
        this.store = store;
        this.kind = kind;
        this.own = own;
        PdfReading reading = own.reading();
        List<FigureRecord> figures = reading.figures()
                .stream()
                .map(figure -> new FigureRecord(Tally.published(figure.item()), figure.value(), figure.page(), null,
                        null))
                .toList();
        this.candidate = new StatementRecord(UUID.randomUUID(), company.id(), read.periodEnd(), ANNUAL, read.basis(),
                1, null, CURRENCY, reading.unitScale(), read.documentId(), StatementOrigin.PDF, null, Instant.EPOCH,
                StatementStatus.HELD, List.of(), null, figures);
    }

    boolean accepts(List<StatementRecord> statements, List<ReadEvidence> readings) {
        return unmet(statements, readings).isEmpty();
    }

    /**
     * Whether any choice of these would do. More evidence only adds witnesses, except for a source
     * that bars acceptance: that one shows alone, by an unmet condition the reading does not have by
     * itself. So the best choice is every source but those.
     */
    boolean couldAccept(List<StatementRecord> statements, List<ReadEvidence> readings) {
        List<String> alone = unmet(List.of(), List.of(own));
        List<ReadEvidence> harmless = readings.stream()
                .filter(one -> one == own || alone.containsAll(unmet(List.of(), List.of(own, one))))
                .toList();
        // A rejection bars its file as a witness, so a rejected statement is left out too.
        List<StatementRecord> kept = statements.stream()
                .filter(one -> one.status() != StatementStatus.REJECTED
                        && alone.containsAll(unmet(List.of(one), List.of(own))))
                .toList();
        return accepts(kept, harmless);
    }

    // As if switched on for the version that read it.
    private List<String> unmet(List<StatementRecord> statements, List<ReadEvidence> readings) {
        return new AutoAcceptance(new WithheldStore(store, statements, readings), own.reading().readerVersion())
                .unmet(kind, candidate, own.reading().readId());
    }
}
