package com.financeengine.filings.internal.accuracy;

import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.internal.accuracy.MeasuredAccuracy.Answer;
import com.financeengine.filings.internal.accuracy.MeasuredAccuracy.FileKey;
import com.financeengine.filings.internal.accuracy.MeasuredAccuracy.YearKey;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.Printed;
import com.financeengine.filings.internal.statement.ReadEvidence;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The counts of one reader version. */
class Tally {

    private final Set<FileKey> counted = new HashSet<>();
    private final Map<YearKey, Year> years = new LinkedHashMap<>();
    private final Count total = new Count();
    private final Map<UUID, Count> companies = new HashMap<>();
    private final Map<Item, Count> items = new EnumMap<>(Item.class);

    private static final class Count {

        private int correct;
        private int wrong;
        private int missing;

        AccuracyReport.Counts report() {
            return new AccuracyReport.Counts(correct, wrong, missing);
        }
    }

    private static final class Year {

        private final int figures;
        private boolean accepted;
        private final Set<Item> covered = EnumSet.noneOf(Item.class);
        private final Set<Item> judged = EnumSet.noneOf(Item.class);
        private final Set<Item> unchecked = EnumSet.noneOf(Item.class);
        private final Map<Item, AccuracyReport.WrongFigure> wrong = new EnumMap<>(Item.class);

        private Year(int figures) {
            this.figures = figures;
        }
    }

    void statement(Company company, YearKey year, StatementRecord key) {
        years.computeIfAbsent(year, one -> new Year(key.figures().size()));
    }

    /**
     * Counts a file once, by the first reading given of it: the newest.
     *
     * @param reading null if the file gave nothing
     */
    void reading(Company company, FileKey file, StatementRecord key, ReadEvidence reading) {
        if (!counted.add(file)) {
            return;
        }
        Map<Item, PdfReading.Figure> read = new EnumMap<>(Item.class);
        if (reading != null) {
            reading.reading().figures().forEach(figure -> read.put(published(figure.item()), figure));
        }
        for (FigureRecord answer : key.figures()) {
            PdfReading.Figure figure = read.get(answer.item());
            List<Count> counts = List.of(total, companies.computeIfAbsent(company.id(), id -> new Count()),
                    items.computeIfAbsent(answer.item(), item -> new Count()));
            if (figure == null) {
                counts.forEach(count -> count.missing++);
            } else if (differs(figure, reading.reading(), answer, key)) {
                counts.forEach(count -> count.wrong++);
            } else {
                counts.forEach(count -> count.correct++);
            }
        }
    }

    /** A reading that is accepted without XBRL: this is coverage. */
    void accepted(YearKey year, StatementRecord key, PdfReading reading) {
        Year of = years.get(year);
        of.accepted = true;
        for (PdfReading.Figure figure : reading.figures()) {
            Item item = published(figure.item());
            if (key.figures().stream().anyMatch(one -> one.item() == item)) {
                of.covered.add(item);
            }
        }
    }

    /** A reading that could be accepted: its figures are held against XBRL. */
    void judged(Company company, YearKey year, StatementRecord key, PdfReading reading, boolean byChecks) {
        Year of = years.get(year);
        for (PdfReading.Figure figure : reading.figures()) {
            Item item = published(figure.item());
            Optional<FigureRecord> answer = key.figures().stream().filter(one -> one.item() == item).findFirst();
            if (answer.isEmpty()) {
                of.unchecked.add(item);
                continue;
            }
            of.judged.add(item);
            if (differs(figure, reading, answer.get(), key)) {
                AccuracyReport.WrongFigure found = new AccuracyReport.WrongFigure(company.id(), company.name(),
                        year.periodEnd(), year.basis(), item, figure.value(), reading.unitScale(),
                        answer.get().value(), key.unitScale(), reading.documentId(), figure.page(), byChecks);
                // One that the checks did take says more than one they would have.
                of.wrong.merge(item, found, (kept, other) -> kept.byChecks() ? kept : other);
            }
        }
    }

    /**
     * To be asked once, after every reading is given.
     *
     * @param followed every company, in the order to list them
     * @param files all those with XBRL for the year that any read knows of
     */
    AccuracyReport.Version report(String version, List<Company> followed, Map<FileKey, Answer> files) {
        int notRead = files.size() - counted.size();
        files.forEach((file, answer) -> reading(answer.company(), file, answer.key(), null));
        return new AccuracyReport.Version(version, years.size(),
                (int) years.values().stream().filter(year -> year.accepted).count(),
                years.values().stream().mapToInt(year -> year.figures).sum(),
                years.values().stream().mapToInt(year -> year.covered.size()).sum(),
                years.values().stream().mapToInt(year -> year.judged.size()).sum(),
                years.values().stream().mapToInt(year -> year.unchecked.size()).sum(),
                notRead,
                total.report(),
                followed.stream()
                        .filter(company -> companies.containsKey(company.id()))
                        .map(company -> new AccuracyReport.OfCompany(company.id(), company.name(),
                                companies.get(company.id()).report()))
                        .toList(),
                items.entrySet()
                        .stream()
                        .map(one -> new AccuracyReport.OfItem(one.getKey(), one.getValue().report()))
                        .toList(),
                years.values()
                        .stream()
                        .flatMap(year -> year.wrong.values().stream())
                        .sorted(Comparator.comparing(AccuracyReport.WrongFigure::company)
                                .thenComparing(AccuracyReport.WrongFigure::periodEnd)
                                .thenComparing(AccuracyReport.WrongFigure::basis)
                                .thenComparing(AccuracyReport.WrongFigure::item))
                        .toList());
    }

    static Item published(com.financeengine.filings.internal.statement.Item item) {
        return Item.valueOf(item.name());
    }

    // Equal in rupees within half of the last place the report prints.
    private static boolean differs(PdfReading.Figure figure, PdfReading reading, FigureRecord answer,
            StatementRecord key) {
        return Printed.differs(figure.item(), figure.value(), reading.unitScale(), answer.value(), key.unitScale());
    }
}
