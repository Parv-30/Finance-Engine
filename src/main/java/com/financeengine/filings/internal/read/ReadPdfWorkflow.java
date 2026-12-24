package com.financeengine.filings.internal.read;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadSection;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.internal.acceptance.PageFingerprint;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.extract.PageText;
import com.financeengine.filings.internal.extract.Problem;
import com.financeengine.filings.internal.extract.ReadFigure;
import com.financeengine.filings.internal.extract.Reading;
import com.financeengine.filings.internal.extract.SourceLine;
import com.financeengine.filings.internal.extract.StatementReader;
import com.financeengine.filings.internal.pdf.PageRules;
import com.financeengine.filings.internal.pdf.PdfDocument;
import com.financeengine.filings.internal.pdf.PdfLimits;
import com.financeengine.filings.internal.pdf.PdfRefusedException;
import com.financeengine.filings.internal.pdf.StatementPageFinder;
import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.PageMarks;
import com.financeengine.filings.internal.statement.PdfOutcome;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.PdfStatements;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the pages of one stored PDF, then offers what was read as a statement. A step writes only in
 * its completion, and only while its read is unfinished, so a killed or repeated step adds nothing.
 */
class ReadPdfWorkflow {

    static final String NAME = "filings.read-pdf";
    static final int MOST_PAGES_OF_A_STATEMENT = 10;

    private static final RetryPolicy RETRY = new RetryPolicy(3, Duration.ofMinutes(1), 3, Duration.ofMinutes(10));
    private static final Duration STEP_TIMEOUT = Duration.ofMinutes(10);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ReadStore store;
    private final DocumentStore documentStore;
    private final Documents documents;
    private final Companies companies;
    private final PdfStatements statements;
    private final StatementReader reader;
    private final Clock clock;

    ReadPdfWorkflow(ReadStore store, DocumentStore documentStore, Documents documents, Companies companies,
            PdfStatements statements, StatementReader reader, Clock clock) {
        this.store = store;
        this.documentStore = documentStore;
        this.documents = documents;
        this.companies = companies;
        this.statements = statements;
        this.reader = reader;
        this.clock = clock;
    }

    private record Input(UUID readId) {
    }

    /** What the check step needs of the reading. No figures if there is nothing to check. */
    private record Checked(UUID readId, BigDecimal unitScale, String readerVersion,
            List<PdfReading.Figure> figures, List<String> problems, boolean pagesFound, List<PageMarks> pages) {
    }

    private record Result(ReadStatus status, ReadPages pages, String readerVersion, BigDecimal unitScale,
            List<ReadLine> lines, List<PdfReading.Figure> figures, List<String> problems, List<PageMarks> marks) {

        static Result without(ReadStatus status, ReadPages pages, String problem) {
            return new Result(status, pages, null, null, List.of(), List.of(), List.of(problem), List.of());
        }
    }

    WorkflowDefinition definition() {
        List<StepDefinition> steps = List.of(step("read", this::read), step("check", this::check));
        return new WorkflowDefinition(NAME, 1, steps, Optional.empty(), false);
    }

    static String input(UUID readId) {
        return JSON.writeValueAsString(new Input(readId));
    }

    private static StepDefinition step(String name, StepHandler handler) {
        return new StepDefinition(name, handler, RETRY, STEP_TIMEOUT);
    }

    private StepResult read(StepContext context) {
        UUID readId = JSON.readValue(context.inputJson(), Input.class).readId();
        // The general workflow request starts any workflow with an empty input: nothing to do.
        if (readId == null) {
            Checked nothing = new Checked(null, null, null, List.of(), List.of(), false, List.of());
            return new StepResult(JSON.writeValueAsString(nothing), List.of(), () -> { });
        }
        ReadRecord read = store.read(readId).orElseThrow();
        Result result = readPages(read);
        Checked next = new Checked(readId, result.unitScale(), result.readerVersion(), result.figures(),
                result.problems(), read.pages() == null, result.marks());
        Runnable writes = () -> {
            if (store.lockUnfinished(readId)) {
                store.saveLines(readId, result.lines());
                store.update(readId, result.status(), result.pages(), result.readerVersion(), result.problems());
            }
        };
        return new StepResult(JSON.writeValueAsString(next), List.of(), writes);
    }

    private StepResult check(StepContext context) {
        Checked checked = JSON.readValue(context.inputJson(), Checked.class);
        Runnable writes = () -> {
            if (!checked.figures().isEmpty() && store.lockUnfinished(checked.readId())) {
                offer(checked);
            }
        };
        return new StepResult("{}", List.of(), writes);
    }

    private void offer(Checked checked) {
        ReadRecord read = store.read(checked.readId()).orElseThrow();
        PdfOutcome outcome = statements.offer(new PdfReading(read.id(), read.documentId(), read.periodEnd(),
                Basis.valueOf(read.basis().name()), checked.readerVersion(), checked.unitScale(),
                checked.figures(), checked.problems(), checked.pagesFound(), checked.pages()));
        List<String> problems = new ArrayList<>(checked.problems());
        problems.addAll(outcome.notes());
        store.update(read.id(), ReadStatus.valueOf(outcome.kind().name()), read.pages(), read.readerVersion(),
                problems);
    }

    private Result readPages(ReadRecord read) {
        DocumentRecord document = documentStore.document(read.documentId()).orElseThrow();
        Company company = companies.company(document.companyId()).orElseThrow();
        try (PdfDocument pdf = PdfDocument.open(documents.content(document.id()).file(), PdfLimits.DEFAULTS,
                clock)) {
            ReadPages pages = read.pages() != null ? read.pages() : find(pdf, read, company);
            return readPages(pdf, read, company, pages);
        } catch (PdfRefusedException refused) {
            return Result.without(ReadStatus.FAILED, read.pages(),
                    "the PDF was refused: " + refused.reason().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
    }

    private static ReadPages find(PdfDocument pdf, ReadRecord read, Company company) {
        StatementPageFinder finder = new StatementPageFinder(PageRules.DEFAULTS);
        Basis basis = Basis.valueOf(read.basis().name());
        return new ReadPages(finder.find(pdf, StatementPart.BALANCE_SHEET, basis, company.name()),
                finder.find(pdf, StatementPart.PROFIT_AND_LOSS, basis, company.name()));
    }

    private Result readPages(PdfDocument pdf, ReadRecord read, Company company, ReadPages pages) {
        List<String> problems = new ArrayList<>();
        Map<StatementPart, List<Integer>> byPart = Map.of(StatementPart.BALANCE_SHEET, pages.balanceSheet(),
                StatementPart.PROFIT_AND_LOSS, pages.profitAndLoss());
        for (StatementPart part : StatementPart.values()) {
            String name = part.name().toLowerCase(Locale.ROOT).replace('_', ' ');
            List<Integer> numbers = byPart.get(part);
            if (numbers.isEmpty()) {
                problems.add("no " + name + " page was found or given");
            }
            if (numbers.size() > MOST_PAGES_OF_A_STATEMENT) {
                return Result.without(ReadStatus.NOTHING, pages, "too many " + name + " pages: give the pages");
            }
            Optional<Integer> missing = numbers.stream().filter(page -> page > pdf.pageCount()).findFirst();
            if (missing.isPresent()) {
                return Result.without(ReadStatus.NOTHING, pages, "the file has no page " + missing.get());
            }
        }
        List<PageText> texts = new ArrayList<>();
        for (StatementPart part : StatementPart.values()) {
            for (int page : byPart.get(part)) {
                texts.add(new PageText(page, part, pdf.words(page), pdf.linesInFileOrder(page)));
            }
        }
        if (texts.isEmpty()) {
            return new Result(ReadStatus.NOTHING, pages, null, null, List.of(), List.of(), problems, List.of());
        }
        texts.sort(Comparator.comparingInt(PageText::number));
        Reading reading = reader.read(ReportingKind.valueOf(company.industry().name()), read.periodEnd(),
                company.name(), texts);
        reading.problems().forEach(problem -> problems.add(clean(problem.detail())));
        List<PageMarks> marks = texts.stream()
                .map(text -> PageFingerprint.marks(text.number(), pdf.lines(text.number()), text.words()))
                .toList();
        return result(pages, reading, problems, marks);
    }

    private static Result result(ReadPages pages, Reading reading, List<String> problems,
            List<PageMarks> marks) {
        Map<com.financeengine.filings.internal.statement.Item, String> ofItem = reading.problems().stream()
                .filter(problem -> problem.item() != null)
                .collect(Collectors.toMap(Problem::item, problem -> clean(problem.detail()),
                        (one, other) -> one + "; " + other));
        List<ReadLine> lines = new ArrayList<>();
        List<PdfReading.Figure> figures = new ArrayList<>();
        reading.figures().forEach((item, figure) -> {
            figure.sources().forEach(source -> lines.add(line(source, item, figure, ofItem.get(item))));
            figures.add(new PdfReading.Figure(item, figure.value(), figure.previous(),
                    figure.sources().getFirst().page(), reading.agreed().contains(item),
                    reading.summed().contains(item)));
        });
        reading.unmatched().forEach(source -> lines.add(line(source, null, null, null)));
        ReadStatus status = figures.isEmpty() ? ReadStatus.NOTHING : ReadStatus.READ;
        return new Result(status, pages, reading.readerVersion(), reading.unitScale(), lines, figures, problems, marks);
    }

    private static ReadLine line(SourceLine source, com.financeengine.filings.internal.statement.Item item,
            ReadFigure figure, String problem) {
        return new ReadLine(item == null ? null : Item.valueOf(item.name()),
                ReadSection.valueOf(source.part().name()), source.page(), clean(source.text()),
                clean(source.currentToken()), clean(source.previousToken()),
                figure == null ? null : figure.value(), figure == null ? null : figure.unitScale(), problem);
    }

    // The text is the file's: the database takes no zero character, and a problem is one line.
    private static String clean(String text) {
        return text == null ? null : text.replace("\u0000", "").replaceAll("\\R", " ");
    }
}
