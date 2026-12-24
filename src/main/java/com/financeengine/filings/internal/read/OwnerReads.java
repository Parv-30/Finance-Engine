package com.financeengine.filings.internal.read;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.InvalidReadException;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.PageNotFoundException;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadDetail;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadNotFoundException;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.pdf.PdfDocument;
import com.financeengine.filings.internal.pdf.PdfLimits;
import com.financeengine.filings.internal.pdf.PdfRefusedException;
import com.financeengine.filings.internal.statement.StatementStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

class OwnerReads implements Reads {

    private static final int MOST_PAGES = 1_000;
    // The owner's dates are Indian ones.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private final ReadStore store;
    private final DocumentStore documentStore;
    private final Documents documents;
    private final Companies companies;
    private final WorkflowLauncher launcher;
    private final EngineRuns runs;
    private final StatementStore statements;
    private final TransactionOperations transaction;
    private final Clock clock;

    OwnerReads(ReadStore store, DocumentStore documentStore, Documents documents, Companies companies,
            WorkflowLauncher launcher, EngineRuns runs, StatementStore statements, TransactionOperations transaction, Clock clock) {
        this.store = store;
        this.documentStore = documentStore;
        this.documents = documents;
        this.companies = companies;
        this.launcher = launcher;
        this.runs = runs;
        this.statements = statements;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Override
    public ReadStarted start(UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages) {
        require(periodEnd != null && basis != null, "A period end and a basis are required");
        require(periodEnd.isBefore(LocalDate.ofInstant(clock.instant(), ZONE)), "The period has not ended");
        ReadPages given = pages == null ? null : checked(pages);
        requireStoredPdf(documentId);
        ReadRecord read = new ReadRecord(UUID.randomUUID(), documentId, periodEnd, basis, given,
                ReadStatus.QUEUED, List.of(), null, null, clock.instant().truncatedTo(ChronoUnit.MICROS), null);
        try {
            return transaction.execute(status -> {
                endFailed();
                store.insert(read);
                UUID runId = launcher.start(ReadPdfWorkflow.NAME, read.id().toString(),
                        ReadPdfWorkflow.input(read.id()));
                store.run(read.id(), runId);
                return new ReadStarted(read.id(), runId);
            });
        } catch (DuplicateKeyException e) {
            throw new ReadConflictException("Another read is unfinished");
        }
    }

    @Override
    public List<ReadRecord> reads(int limit) {
        require(limit > 0, "The limit must be above zero");
        return store.reads(limit).stream().map(this::asItStands).toList();
    }

    @Override
    public ReadDetail read(UUID id) {
        ReadRecord read = store.read(id).orElseThrow(() -> new ReadNotFoundException(id));
        return new ReadDetail(asItStands(read), store.lines(id));
    }

    @Override
    public String sheet(UUID readId) {
        ReadDetail detail = read(readId);
        ReadRecord read = detail.read();
        // Only a held reading has been through every check, against its statement and the year before.
        if (read.status() != ReadStatus.HELD) {
            throw new ReadConflictException("Only a reading that made a statement has a sheet");
        }
        List<String> reasons = new ArrayList<>(read.problems());
        StatementRecord statement = statements.statement(read.statementId()).orElseThrow();
        requireNoRejection(statement);
        reasons.addAll(statement.holdReasons());
        Set<Item> doubted = ReadingSheet.doubted(reasons)
                .orElseThrow(() -> new ReadConflictException("The reading has a doubt that is not about single "
                        + "figures: type the sheet from the pages"));
        List<ReadLine> figures = ReadingSheet.figures(detail.lines(), doubted);
        if (figures.isEmpty()) {
            throw new ReadConflictException("The read has no figure to put in a sheet");
        }
        DocumentRecord document = document(read.documentId());
        // Any of them names the company at import; the latest is the one in use.
        String isin = companies.company(document.companyId()).orElseThrow().isins().getLast();
        return ReadingSheet.write(read, isin, document.sha256(), figures);
    }

    // The owner has said those figures are wrong: an unedited sheet must not bring them back.
    private void requireNoRejection(StatementRecord own) {
        boolean rejected = statements.statements(own.companyId()).stream()
                .anyMatch(one -> one.status() == StatementStatus.REJECTED && one.basis() == own.basis()
                        && one.periodEnd().equals(own.periodEnd()));
        if (rejected) {
            throw new ReadConflictException("A statement of this year is rejected: type the sheet from the pages");
        }
    }

    // One at a time: drawing a page takes much memory.
    @Override
    public synchronized byte[] pageImage(UUID documentId, int page) {
        require(page >= 1 && page <= MOST_PAGES, "A page number is not acceptable");
        requireStoredPdf(documentId);
        try (PdfDocument pdf = PdfDocument.open(documents.content(documentId).file(), PdfLimits.DEFAULTS, clock)) {
            if (page > pdf.pageCount()) {
                throw new PageNotFoundException(page);
            }
            return pdf.png(page);
        } catch (PdfRefusedException refused) {
            throw new ReadConflictException("The PDF was refused: "
                    + refused.reason().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
    }

    // A run that failed leaves its read unfinished in the table; it must not block the next one.
    private void endFailed() {
        store.unfinished().map(this::asItStands).ifPresent(read -> {
            if (read.status() != ReadStatus.FAILED) {
                throw new ReadConflictException("Another read is unfinished");
            }
            store.update(read.id(), read.status(), read.pages(), read.readerVersion(), read.problems());
        });
    }

    private ReadRecord asItStands(ReadRecord read) {
        boolean unfinished = read.status() == ReadStatus.QUEUED || read.status() == ReadStatus.READ;
        boolean failed = unfinished && runs.run(read.runId())
                .filter(run -> run.run().status() == RunStatus.FAILED)
                .isPresent();
        if (!failed) {
            return read;
        }
        List<String> problems = new ArrayList<>(read.problems());
        problems.add("the run failed");
        return new ReadRecord(read.id(), read.documentId(), read.periodEnd(), read.basis(), read.pages(),
                ReadStatus.FAILED, List.copyOf(problems), read.readerVersion(), read.runId(), read.createdAt(),
                read.statementId());
    }

    private DocumentRecord document(UUID id) {
        return documentStore.document(id).orElseThrow(() -> new DocumentNotFoundException(id));
    }

    private void requireStoredPdf(UUID documentId) {
        DocumentRecord document = document(documentId);
        if (document.status() != DocumentStatus.STORED || !startsAsPdf(documentId)) {
            throw new ReadConflictException("The document is not a stored PDF");
        }
    }

    private boolean startsAsPdf(UUID documentId) {
        try (InputStream file = Files.newInputStream(documents.content(documentId).file())) {
            return new String(file.readNBytes(1024), StandardCharsets.ISO_8859_1).contains("%PDF-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ReadPages checked(ReadPages pages) {
        List<Integer> balance = checked(pages.balanceSheet());
        List<Integer> profit = checked(pages.profitAndLoss());
        require(!balance.isEmpty() || !profit.isEmpty(), "No page is given");
        return new ReadPages(balance, profit);
    }

    private static List<Integer> checked(List<Integer> pages) {
        if (pages == null) {
            return List.of();
        }
        require(pages.size() <= ReadPdfWorkflow.MOST_PAGES_OF_A_STATEMENT, "Too many pages for one statement");
        require(pages.stream().allMatch(page -> page != null && page >= 1 && page <= MOST_PAGES),
                "A page number is not acceptable");
        return pages.stream().distinct().sorted().toList();
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidReadException(reason);
        }
    }
}
