package com.financeengine.web.internal.ask;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Explanations;
import com.financeengine.research.api.ScreeningUnavailableException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** What is stored about one company. */
@Component
class CompanyAnswers {

    private static final int STATEMENTS = 200;

    private static final Map<Item, String> LABELS = Map.of(Item.REVENUE, "Sales (revenue)",
            Item.INTEREST_EARNED, "Interest earned (a bank's sales)",
            Item.PROFIT_AFTER_TAX, "Profit after tax",
            Item.BORROWINGS_LONG, "Long-term borrowings (debt)",
            Item.BORROWINGS_SHORT, "Short-term borrowings (debt)",
            Item.TOTAL_ASSETS, "Total assets (everything it owns)",
            Item.CASH, "Cash", Item.OPERATING_CASH_FLOW, "Cash flow from the business");

    private static final Map<CompanyWarning, String> WARNINGS = Map.of(
            CompanyWarning.LOSS, "it made a loss",
            CompanyWarning.EQUITY_NOT_POSITIVE, "it owes more than it owns",
            CompanyWarning.HIGH_DEBT, "its debt is high",
            CompanyWarning.LOW_INTEREST_COVER, "its profit barely covers the interest it pays",
            CompanyWarning.REVENUE_DOWN, "its sales went down",
            CompanyWarning.PROFIT_WITHOUT_CASH, "it shows a profit but no cash came in from the business",
            CompanyWarning.HIGH_NPA, "it has many loans that are not being repaid",
            CompanyWarning.STATEMENT_HELD, "some of its figures are waiting for your review",
            CompanyWarning.POSSIBLE_MISSING_ACTION, "a share split or bonus may be missing from the records",
            CompanyWarning.STALE, "its figures or share price are old");

    private final Financials financials;
    private final StatementReview statements;
    private final ReportNotes notes;
    private final SharePrices prices;
    private final CompanyScores scores;
    private final Explanations explanations;
    private final Clock clock;

    CompanyAnswers(Financials financials, StatementReview statements, ReportNotes notes, SharePrices prices,
            CompanyScores scores, Explanations explanations, Clock clock) {
        this.financials = financials;
        this.statements = statements;
        this.notes = notes;
        this.prices = prices;
        this.scores = scores;
        this.explanations = explanations;
        this.clock = clock;
    }

    void overview(Company company, Reply reply) {
        Optional<CompanyScore> score = score(company.id());
        if (score.isEmpty()) {
            reply.missing("There is no score for " + company.name() + " yet", page(company));
        } else {
            scoreLines(company, score.get(), reply);
        }
        explanations.latest(company.id()).ifPresent(explanation -> {
            int source = reply.source(Answer.Kind.SCORECARD, "AI explanation of " + company.name()
                    + ", written from figures of " + explanation.asOf(), page(company), explanation.asOf());
            reply.writtenByAi(explanation.text(), source);
            if (explanation.outOfDate()) {
                reply.text(company.name() + ": the explanation above was written from older figures", source);
            }
        });
    }

    private Optional<CompanyScore> score(UUID companyId) {
        try {
            return scores.score(companyId, today());
        } catch (ScreeningUnavailableException e) {
            return Optional.empty();
        }
    }

    private void scoreLines(Company company, CompanyScore score, Reply reply) {
        List<Integer> used = new ArrayList<>();
        used.add(scorecard(company, today(), reply));
        List<StatementRecord> records = statements.statements(company.id(), STATEMENTS);
        records.stream()
                .filter(record -> score.statementIds().contains(record.id())
                        || score.badLoansStatementId().filter(record.id()::equals).isPresent())
                .forEach(record -> used.add(statement(company, record, reply)));
        int[] sources = used.stream().mapToInt(Integer::intValue).toArray();
        score.overall().ifPresentOrElse(
                overall -> reply.value(company.name() + ": overall score out of 100", overall, "SCORE", sources),
                () -> reply.missing("The overall score is not known: not all of its parts are", page(company)));
        score.components().forEach((part, value) -> reply.value(
                company.name() + ": " + word(part.name()) + " score out of 100", value, "SCORE", sources));
        score.warnings().forEach(warning -> reply.text(
                company.name() + ": warning, " + WARNINGS.get(warning), sources));
        score.price().ifPresent(price -> reply.value(
                company.name() + ": share price used, closing price of " + price.date(),
                price.close(), "INR", priceSource(company, price.date(), reply)));
    }

    void price(Company company, Reply reply) {
        prices.latest(company.isins(), today()).ifPresentOrElse(
                price -> reply.value("Closing price of one share of " + company.name() + " on " + price.date(),
                        price.close(), "INR", priceSource(company, price.date(), reply)),
                () -> reply.missing("No share price is stored for " + company.name(), page(company)));
    }

    void unavailable(Company company, String figure, Reply reply) {
        reply.missing("Ask cannot show " + figure + " of " + company.name() + " yet", page(company));
    }

    /** The figures of the latest accepted annual statement, each as stored. */
    void figures(Company company, List<Item> asked, Reply reply) {
        Optional<Statement> latest = latest(company.id(), Basis.CONSOLIDATED)
                .or(() -> latest(company.id(), Basis.STANDALONE));
        if (financials.hasHeld(company.id())) {
            reply.missing("Some figures of " + company.name() + " are waiting for your review", "#/review");
        }
        if (latest.isEmpty()) {
            reply.missing("No annual figures are stored for " + company.name(), page(company));
            return;
        }
        Statement statement = latest.get();
        Optional<StatementRecord> record = statements.statements(company.id(), STATEMENTS).stream()
                .filter(one -> one.id().equals(statement.id()))
                .findFirst();
        String period = ", year to " + statement.periodEnd() + (statement.basis() == Basis.CONSOLIDATED
                ? " (the company with its subsidiaries)" : " (the company alone)");
        for (Item item : forIndustry(company, asked)) {
            if (!statement.rupees().containsKey(item) || record.isEmpty()) {
                reply.missing(LABELS.get(item) + " is not in the latest statement of " + company.name(),
                        page(company));
            } else {
                reply.value(company.name() + ": " + LABELS.get(item) + period, statement.rupees().get(item), "INR",
                        figure(company, record.get(), item, reply));
            }
        }
    }

    private static List<Item> forIndustry(Company company, List<Item> asked) {
        return asked.stream()
                .map(item -> item == Item.REVENUE && company.industry() == Industry.BANK
                        ? Item.INTEREST_EARNED : item)
                .toList();
    }

    private Optional<Statement> latest(UUID companyId, Basis basis) {
        List<Statement> annual = financials.annual(companyId, basis, today());
        return annual.isEmpty() ? Optional.empty() : Optional.of(annual.getLast());
    }

    void risks(Company company, Reply reply) {
        List<ReportNote> found = notes.notes(company.id());
        if (found.isEmpty()) {
            reply.missing("No notes from the reports of " + company.name() + " are stored",
                    page(company) + "/reports");
        }
        for (ReportNote note : found) {
            int source = reply.source(Answer.Kind.REPORT_QUOTE, "Report of " + company.name() + ", page " + note.page(),
                    pageImage(note.documentId(), note.page()), LocalDate.ofInstant(note.createdAt(), clock.getZone()));
            reply.writtenByAi(note.topic() + ": " + note.summary(), source);
            reply.text(company.name() + ", the report's words: \u201c" + note.quote() + "\u201d", source);
        }
    }

    private int figure(Company company, StatementRecord record, Item item, Reply reply) {
        Optional<FigureRecord> figure = record.figures().stream().filter(one -> one.item() == item).findFirst();
        Integer page = figure.map(FigureRecord::page).orElse(null);
        if (page != null) {
            return fromPage(company, record, page, reply);
        }
        return fromFile(company, record, figure.map(FigureRecord::tag).orElse(null),
                figure.map(FigureRecord::context).orElse(null), reply);
    }

    private int statement(Company company, StatementRecord record, Reply reply) {
        return record.figures().stream()
                .map(FigureRecord::page)
                .filter(Objects::nonNull)
                .findFirst()
                .map(page -> fromPage(company, record, page, reply))
                .orElseGet(() -> fromFile(company, record, null, null, reply));
    }

    private static int fromPage(Company company, StatementRecord record, int page, Reply reply) {
        return reply.source(Answer.Kind.STATEMENT_PAGE,
                company.name() + ": statement for the year to " + record.periodEnd() + ", page " + page,
                pageImage(record.documentId(), page), published(record));
    }

    private static int fromFile(Company company, StatementRecord record, String tag, String context, Reply reply) {
        String where = tag == null ? "" : ", XBRL tag " + tag + (context == null ? "" : " (" + context + ")");
        return reply.source(Answer.Kind.STATEMENT_TAG,
                company.name() + ": statement for the year to " + record.periodEnd() + where,
                "/api/v1/documents/" + record.documentId() + "/content", published(record));
    }

    private static LocalDate published(StatementRecord record) {
        return record.publishedOn() == null ? record.periodEnd() : record.publishedOn();
    }

    private static String pageImage(UUID documentId, int page) {
        return "/api/v1/documents/" + documentId + "/pages/" + page + "/image";
    }

    private static int scorecard(Company company, LocalDate asOf, Reply reply) {
        return reply.source(Answer.Kind.SCORECARD, "Scorecard of " + company.name(), page(company), asOf);
    }

    private static int priceSource(Company company, LocalDate date, Reply reply) {
        return reply.source(Answer.Kind.PRICE, "Imported closing price of " + company.name() + " on " + date, page(company), date);
    }

    private static String page(Company company) {
        return "#/companies/" + company.id();
    }

    private static String word(String constant) {
        return constant.charAt(0) + constant.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
