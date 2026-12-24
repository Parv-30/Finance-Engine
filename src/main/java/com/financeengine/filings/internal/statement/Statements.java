package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.InvalidStatementException;
import com.financeengine.filings.api.SheetImportReport;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementConflictException;
import com.financeengine.filings.api.StatementNotFoundException;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.xbrl.XbrlReader;
import com.financeengine.filings.internal.xbrl.XbrlRejectedException;
import com.financeengine.filings.internal.xbrl.XbrlSource;
import com.financeengine.filings.internal.xbrl.XbrlStatement;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Storing, deciding and reading statements. A stored revision is never changed, except that a held
 * one is decided once. Each sheet file, XBRL document or decision is one transaction.
 */
class Statements implements Financials, StatementReview, PdfStatements {

    private static final Logger LOG = LoggerFactory.getLogger(Statements.class);
    private static final int ANNUAL = 12;
    private static final String CURRENCY = "INR";
    private static final int MAX_NOTE = 2000;
    // The owner's dates are Indian ones.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private final StatementStore store;
    private final Companies companies;
    private final CompanyAdmin register;
    private final Documents documents;
    private final Path dataDir;
    private final TransactionOperations transaction;
    private final Acceptance acceptance;
    private final Clock clock;

    Statements(StatementStore store, Companies companies, CompanyAdmin register, Documents documents, Path dataDir,
            TransactionOperations transaction, Acceptance acceptance, Clock clock) {
        this.store = store;
        this.companies = companies;
        this.register = register;
        this.documents = documents;
        this.dataDir = dataDir;
        this.transaction = transaction;
        this.acceptance = acceptance;
        this.clock = clock;
    }

    /**
     * A statement ready to be judged and stored.
     *
     * @param givenOn the publication date the source gives, without the document's standing in
     * @param publishedOn the one to record
     */
    private record Incoming(Company company, SourceDocument document, StatementOrigin origin, LocalDate periodEnd,
            com.financeengine.filings.api.Basis basis, Boolean audited, BigDecimal unitScale, LocalDate givenOn,
            LocalDate publishedOn, List<FigureRecord> figures) {

        Amounts amounts() {
            Map<Item, BigDecimal> values = new EnumMap<>(Item.class);
            figures.forEach(figure -> values.put(internal(figure.item()), figure.value()));
            return new Amounts(unitScale, values);
        }
    }

    @Override
    public List<Statement> annual(UUID companyId, com.financeengine.filings.api.Basis basis, LocalDate asOf) {
        return latestAccepted(store.statements(companyId).stream()
                .filter(one -> one.basis() == basis && !knownFrom(one).isAfter(asOf)))
                .values()
                .stream()
                .map(Statements::published)
                .toList();
    }

    @Override
    public boolean hasHeld(UUID companyId) {
        return store.statements(companyId).stream().anyMatch(one -> one.status() == StatementStatus.HELD);
    }

    @Override
    public SheetImportReport importSheets() {
        int added = 0;
        int unchanged = 0;
        int held = 0;
        List<SheetImportReport.Rejected> rejected = new ArrayList<>();
        for (Path file : sheets()) {
            String name = file.getFileName().toString();
            try {
                List<Optional<StatementRecord>> stored = importSheet(file);
                for (Optional<StatementRecord> one : stored) {
                    if (one.isEmpty()) {
                        unchanged++;
                    } else if (one.get().status() == StatementStatus.HELD) {
                        held++;
                    } else {
                        added++;
                    }
                }
            } catch (SheetRejectedException e) {
                rejected.add(new SheetImportReport.Rejected(name, e.problems()));
            } catch (IOException e) {
                rejected.add(new SheetImportReport.Rejected(name, List.of("could not be read")));
            } catch (DataAccessException | TransactionException e) {
                LOG.warn("A sheet could not be stored: {}", e.getClass().getName());
                rejected.add(new SheetImportReport.Rejected(name, List.of("could not be stored")));
            }
        }
        return new SheetImportReport(added, unchanged, held, List.copyOf(rejected));
    }

    @Override
    public List<StatementRecord> readXbrl(UUID documentId) {
        SourceDocument document = store.document(documentId)
                .orElseThrow(() -> new DocumentNotFoundException(documentId));
        Company company = company(document.companyId());
        List<XbrlStatement> read = xbrl(documents.content(documentId).file());
        return transaction.execute(status -> {
            store.lock(company.id());
            List<StatementRecord> stored = read.stream()
                    .map(one -> store(company, document, one))
                    .flatMap(Optional::stream)
                    .toList();
            judge(company);
            return stored;
        });
    }

    @Override
    public PdfOutcome offer(PdfReading reading) {
        SourceDocument document = store.document(reading.documentId())
                .orElseThrow(() -> new DocumentNotFoundException(reading.documentId()));
        Company company = company(document.companyId());
        store.lock(company.id());
        // First: a reading is evidence for others whether or not it makes a statement.
        store.saveReading(reading);
        PdfOutcome outcome = take(company, document, reading);
        judge(company);
        return outcome;
    }

    private PdfOutcome take(Company company, SourceDocument document, PdfReading reading) {
        Incoming incoming = incoming(company, document, reading);
        List<StatementRecord> all = store.statements(company.id());
        Optional<StatementRecord> accepted = Optional.ofNullable(latestAccepted(all.stream()
                .filter(one -> one.basis() == incoming.basis() && one.origin() != StatementOrigin.PDF))
                .get(incoming.periodEnd()));
        if (accepted.isPresent()) {
            return new PdfOutcome(PdfOutcome.Kind.COMPARED, differences(reading, accepted.get()));
        }
        List<StatementRecord> revisions = revisions(all, incoming);
        if (revisions.stream().anyMatch(one -> same(one, incoming)
                && store.readBy(one.id(), reading.readerVersion(), reading.pagesFound()))) {
            return new PdfOutcome(PdfOutcome.Kind.UNCHANGED, List.of());
        }
        List<String> reasons = new ArrayList<>(StatementChecks
                .check(kind(company), reading.basis(), incoming.amounts(), previous(all, incoming))
                .stream()
                .map(Hold::reason)
                .toList());
        reasons.addAll(reading.reasons());
        reasons.addAll(previousYearDifferences(reading, all, incoming));
        if (acceptance.on(reading.readerVersion())) {
            reasons.addAll(acceptance.unmet(kind(company), record(incoming, revisions, reasons), reading.readId()));
        } else {
            reasons.add(OWNER_DECIDES);
        }
        // Held at first even with no reason: only the judging accepts, with its evidence.
        store.insert(held(record(incoming, revisions, reasons)), reading.readId());
        return new PdfOutcome(PdfOutcome.Kind.HELD, List.of());
    }

    private static StatementRecord held(StatementRecord one) {
        return new StatementRecord(one.id(), one.companyId(), one.periodEnd(), one.months(), one.basis(),
                one.revision(), one.audited(), one.currency(), one.unitScale(), one.documentId(), one.origin(),
                one.publishedOn(), one.recordedAt(), StatementStatus.HELD, one.holdReasons(), null, one.figures());
    }

    private void judge(Company company) {
        acceptance.judge(company.id(), kind(company));
    }

    private static ReportingKind kind(Company company) {
        return ReportingKind.valueOf(company.industry().name());
    }

    private Incoming incoming(Company company, SourceDocument document, PdfReading reading) {
        List<FigureRecord> figures = reading.figures().stream()
                .sorted(Comparator.comparing(PdfReading.Figure::item))
                .map(figure -> new FigureRecord(published(figure.item()), figure.value(), figure.page(), null, null))
                .toList();
        return new Incoming(company, document, StatementOrigin.PDF, reading.periodEnd(),
                published(reading.basis()), null, reading.unitScale(), null,
                publishedOn(null, document, reading.periodEnd()), figures);
    }

    private static List<String> differences(PdfReading reading, StatementRecord accepted) {
        return reading.figures().stream()
                .filter(figure -> differs(figure.item(), figure.value(), reading.unitScale(), accepted))
                .map(figure -> figure.item().code() + " differs from the accepted figures")
                .toList();
    }

    private static List<String> previousYearDifferences(PdfReading reading, List<StatementRecord> all,
            Incoming incoming) {
        StatementRecord before = latestAccepted(all.stream().filter(one -> one.basis() == incoming.basis()))
                .get(incoming.periodEnd().minusYears(1));
        if (before == null) {
            return List.of();
        }
        return reading.figures().stream()
                .filter(figure -> figure.previous() != null
                        && differs(figure.item(), figure.previous(), reading.unitScale(), before))
                .map(figure -> figure.item().code()
                        + ": the previous year column differs from the accepted figures")
                .toList();
    }

    // Equal within half of the last printed place; an item the statement lacks cannot differ.
    private static boolean differs(Item item, BigDecimal printed, BigDecimal unitScale, StatementRecord stored) {
        return stored.figures().stream()
                .filter(figure -> figure.item() == published(item))
                .anyMatch(figure -> Printed.differs(item, printed, unitScale, figure.value(), stored.unitScale()));
    }

    private static List<StatementRecord> revisions(List<StatementRecord> all, Incoming incoming) {
        return all.stream()
                .filter(one -> one.basis() == incoming.basis() && one.months() == ANNUAL
                        && one.periodEnd().equals(incoming.periodEnd()))
                .toList();
    }

    // The next revision, held if there is any reason.
    private StatementRecord record(Incoming incoming, List<StatementRecord> revisions, List<String> reasons) {
        return new StatementRecord(UUID.randomUUID(), incoming.company().id(), incoming.periodEnd(), ANNUAL,
                incoming.basis(), revisions.stream().mapToInt(StatementRecord::revision).max().orElse(0) + 1,
                incoming.audited(), CURRENCY, incoming.unitScale(), incoming.document().id(), incoming.origin(),
                incoming.publishedOn(), clock.instant().truncatedTo(ChronoUnit.MICROS),
                reasons.isEmpty() ? StatementStatus.ACCEPTED : StatementStatus.HELD, List.copyOf(reasons), null,
                incoming.figures());
    }

    @Override
    public List<StatementRecord> statements(UUID companyId, int limit) {
        requireLimit(limit);
        company(companyId);
        return store.statements(companyId).stream()
                .sorted(Comparator.comparing(StatementRecord::periodEnd).reversed()
                        .thenComparing(StatementRecord::basis)
                        .thenComparing(Comparator.comparingInt(StatementRecord::revision).reversed()))
                .limit(limit)
                .toList();
    }

    @Override
    public List<StatementRecord> held(int limit) {
        requireLimit(limit);
        return store.held(limit);
    }

    @Override
    public StatementRecord accept(UUID id, String note) {
        if (note == null || note.isBlank()) {
            throw new InvalidStatementException("A note is required to accept a held statement");
        }
        return decide(id, StatementStatus.ACCEPTED, note);
    }

    @Override
    public StatementRecord reject(UUID id, String note) {
        return decide(id, StatementStatus.REJECTED, note);
    }

    private StatementRecord decide(UUID id, StatementStatus decision, String note) {
        String kept = note == null || note.isBlank() ? null : note.strip();
        if (kept != null && kept.length() > MAX_NOTE) {
            throw new InvalidStatementException("The note is longer than " + MAX_NOTE + " characters");
        }
        return transaction.execute(status -> {
            // So that no judging runs beside the decision.
            store.statement(id).ifPresent(one -> store.lock(one.companyId()));
            boolean decided = store.decide(id, decision, kept);
            StatementRecord statement = store.statement(id)
                    .orElseThrow(() -> new StatementNotFoundException(id));
            if (!decided) {
                throw new StatementConflictException(
                        "Only a held statement can be accepted, and only a held or checked one rejected");
            }
            return statement;
        });
    }

    private List<Path> sheets() {
        Path inbox = dataDir.resolve("inbox");
        if (!Files.isDirectory(inbox)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(inbox)) {
            return entries
                    .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
                    .sorted(Comparator.comparing((Path file) -> file.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Empty for a statement that was already stored. */
    private List<Optional<StatementRecord>> importSheet(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new SheetRejectedException("not an ordinary file");
        }
        List<SheetStatement> sheet;
        try (InputStream in = Files.newInputStream(file)) {
            sheet = StatementSheet.read(in);
        }
        return transaction.execute(status -> {
            // Everything is matched before anything is stored.
            List<Incoming> incoming = incoming(sheet);
            // Always in the same order, so that two imports cannot wait on each other.
            incoming.stream().map(one -> one.company().id()).distinct().sorted().forEach(store::lock);
            // Oldest first, so that a year is compared with the one before it in the same file.
            List<Optional<StatementRecord>> stored = incoming.stream()
                    .sorted(Comparator.comparing(Incoming::periodEnd))
                    .map(one -> store(one, List.of()))
                    .toList();
            incoming.stream().map(Incoming::company).distinct().forEach(this::judge);
            return stored;
        });
    }

    private List<Incoming> incoming(List<SheetStatement> sheet) {
        List<Company> all = companies.all();
        List<Incoming> incoming = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (SheetStatement statement : sheet) {
            Optional<Company> company = all.stream()
                    .filter(one -> one.isins().contains(statement.isin()))
                    .findFirst();
            if (company.isEmpty()) {
                problems.add("no company has the ISIN " + statement.isin());
                continue;
            }
            Optional<SourceDocument> document = store.document(company.get().id(), statement.documentSha256());
            if (document.isEmpty()) {
                problems.add(statement.isin() + " " + statement.periodEnd()
                        + ": the company has no document with this SHA-256");
                continue;
            }
            List<FigureRecord> figures = statement.figures().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(figure -> new FigureRecord(published(figure.getKey()), figure.getValue().value(),
                            figure.getValue().page(), null, null))
                    .toList();
            incoming.add(new Incoming(company.get(), document.get(), StatementOrigin.SHEET, statement.periodEnd(),
                    published(statement.basis()), statement.audited(), statement.unitScale(),
                    statement.publishedOn(),
                    publishedOn(statement.publishedOn(), document.get(), statement.periodEnd()), figures));
        }
        if (!problems.isEmpty()) {
            throw new SheetRejectedException(problems);
        }
        return incoming;
    }

    private static List<XbrlStatement> xbrl(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return XbrlReader.read(in);
        } catch (XbrlRejectedException e) {
            throw new InvalidStatementException(e.getMessage());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Optional<StatementRecord> store(Company company, SourceDocument document, XbrlStatement read) {
        SheetStatement statement = read.statement();
        List<FigureRecord> figures = statement.figures().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(figure -> {
                    XbrlSource source = read.sources().get(figure.getKey());
                    return new FigureRecord(published(figure.getKey()), figure.getValue().value(), null,
                            source.tag(), source.context());
                })
                .toList();
        Incoming incoming = new Incoming(company, document, StatementOrigin.XBRL, statement.periodEnd(),
                published(statement.basis()), statement.audited(), statement.unitScale(),
                statement.publishedOn(), publishedOn(statement.publishedOn(), document, statement.periodEnd()),
                figures);
        List<Hold> readHolds = new ArrayList<>(read.readHolds());
        if (statement.isin() == null) {
            if (!trades(company, read.symbol())) {
                readHolds.add(new Hold(Check.COMPANY_MISMATCH,
                        "the file names no ISIN and its symbol is not the company's"));
            }
        } else if (!company.isins().contains(statement.isin())) {
            readHolds.add(new Hold(Check.COMPANY_MISMATCH, "the file is of another company's ISIN"));
        }
        return store(incoming, readHolds);
    }

    private boolean trades(Company company, String symbol) {
        return register.companies(Integer.MAX_VALUE).stream()
                .anyMatch(one -> one.id().equals(company.id()) && symbol.equalsIgnoreCase(one.symbol()));
    }

    // The document's date stands in for one the source does not give.
    private static LocalDate publishedOn(LocalDate given, SourceDocument document, LocalDate periodEnd) {
        if (given != null) {
            return given;
        }
        LocalDate ofDocument = document.publishedOn();
        return ofDocument != null && ofDocument.isAfter(periodEnd) ? ofDocument : null;
    }

    /**
     * Stores the next revision, unless the same statement is there already. An older revision counts
     * too, so that importing an old file again does not undo a restatement. A sheet and an XBRL file
     * are not the same statement even with equal figures, as only the latter says where each is from.
     */
    private Optional<StatementRecord> store(Incoming incoming, List<Hold> readHolds) {
        List<StatementRecord> all = store.statements(incoming.company().id());
        List<StatementRecord> revisions = revisions(all, incoming);
        if (revisions.stream().anyMatch(one -> same(one, incoming))) {
            return Optional.empty();
        }
        List<Hold> holds = new ArrayList<>(readHolds);
        holds.addAll(StatementChecks.check(kind(incoming.company()), internal(incoming.basis()),
                incoming.amounts(), previous(all, incoming)));
        holds.addAll(againstChecked(revisions, incoming));
        StatementRecord statement = record(incoming, revisions, holds.stream().map(Hold::reason).toList());
        store.insert(statement, null);
        return Optional.of(statement);
    }

    // What the checks accepted is not replaced by evidence that disagrees: the owner decides.
    private List<Hold> againstChecked(List<StatementRecord> revisions, Incoming incoming) {
        boolean disagrees = revisions.stream()
                .filter(one -> store.acceptedByChecks(one.id()))
                .anyMatch(one -> one.figures().stream().anyMatch(figure -> incoming.figures().stream()
                        .anyMatch(other -> other.item() == figure.item() && Printed.differs(internal(figure.item()),
                                figure.value(), one.unitScale(), other.value(), incoming.unitScale()))));
        return disagrees
                ? List.of(new Hold(Check.DIFFERS_FROM_ACCEPTED, "differs from the statement the checks accepted"))
                : List.of();
    }

    // A source that gives no publication date does not differ in it: the document's may be set later.
    private static boolean same(StatementRecord stored, Incoming incoming) {
        if (stored.origin() != incoming.origin()
                || !stored.documentId().equals(incoming.document().id())
                || !Objects.equals(stored.audited(), incoming.audited())
                || incoming.givenOn() != null && !incoming.givenOn().equals(stored.publishedOn())
                || stored.unitScale().compareTo(incoming.unitScale()) != 0
                || stored.figures().size() != incoming.figures().size()) {
            return false;
        }
        Map<com.financeengine.filings.api.Item, BigDecimal> values = new EnumMap<>(
                com.financeengine.filings.api.Item.class);
        stored.figures().forEach(figure -> values.put(figure.item(), figure.value()));
        return incoming.figures().stream().allMatch(figure -> values.containsKey(figure.item())
                && values.get(figure.item()).compareTo(figure.value()) == 0);
    }

    private static Optional<Amounts> previous(List<StatementRecord> all, Incoming incoming) {
        return Optional.ofNullable(latestAccepted(all.stream()
                .filter(one -> one.basis() == incoming.basis() && one.periodEnd().isBefore(incoming.periodEnd())))
                .lastEntry())
                .map(entry -> {
                    Map<Item, BigDecimal> values = new EnumMap<>(Item.class);
                    entry.getValue().figures()
                            .forEach(figure -> values.put(internal(figure.item()), figure.value()));
                    return new Amounts(entry.getValue().unitScale(), values);
                });
    }

    /** The latest accepted annual revision of each period, by period end. */
    private static TreeMap<LocalDate, StatementRecord> latestAccepted(Stream<StatementRecord> statements) {
        TreeMap<LocalDate, StatementRecord> latest = new TreeMap<>();
        statements.filter(one -> one.status() == StatementStatus.ACCEPTED && one.months() == ANNUAL)
                .forEach(one -> latest.merge(one.periodEnd(), one,
                        (kept, other) -> other.revision() > kept.revision() ? other : kept));
        return latest;
    }

    private static LocalDate knownFrom(StatementRecord statement) {
        return statement.publishedOn() != null
                ? statement.publishedOn()
                : LocalDate.ofInstant(statement.recordedAt(), ZONE);
    }

    private static Statement published(StatementRecord statement) {
        Map<com.financeengine.filings.api.Item, BigDecimal> rupees = new EnumMap<>(
                com.financeengine.filings.api.Item.class);
        statement.figures().forEach(figure -> rupees.put(figure.item(),
                internal(figure.item()).kind() == Item.Kind.MONEY
                        ? figure.value().multiply(statement.unitScale())
                        : figure.value()));
        // A note on an accepted statement is only ever the owner's.
        return new Statement(statement.id(), statement.periodEnd(), statement.basis(), statement.revision(),
                statement.audited(), statement.currency(), statement.decisionNote() != null, knownFrom(statement),
                Map.copyOf(rupees));
    }

    private Company company(UUID id) {
        return companies.company(id).orElseThrow(() -> new CompanyNotFoundException(id));
    }

    private static void requireLimit(int limit) {
        if (limit <= 0) {
            throw new InvalidStatementException("The limit must be above zero");
        }
    }

    private static Item internal(com.financeengine.filings.api.Item item) {
        return Item.valueOf(item.name());
    }

    private static com.financeengine.filings.internal.statement.Basis internal(
            com.financeengine.filings.api.Basis basis) {
        return com.financeengine.filings.internal.statement.Basis.valueOf(basis.name());
    }

    private static com.financeengine.filings.api.Item published(Item item) {
        return com.financeengine.filings.api.Item.valueOf(item.name());
    }

    private static com.financeengine.filings.api.Basis published(
            com.financeengine.filings.internal.statement.Basis basis) {
        return com.financeengine.filings.api.Basis.valueOf(basis.name());
    }
}
