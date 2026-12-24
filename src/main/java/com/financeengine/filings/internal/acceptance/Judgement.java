package com.financeengine.filings.internal.acceptance;

import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.Amounts;
import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.Printed;
import com.financeengine.filings.internal.statement.ReadEvidence;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.SourceDocument;
import com.financeengine.filings.internal.statement.StatementChecks;
import com.financeengine.filings.internal.statement.StatementStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One held statement weighed against everything else known of its company. */
class Judgement {

    private static final int ANNUAL = 12;

    private final StatementStore store;
    private final String version;
    private final ReportingKind kind;
    private final StatementRecord candidate;
    private final List<StatementRecord> statements;
    private final List<ReadEvidence> readings;
    private final ReadEvidence own;
    /** Files with a rejected statement: they say nothing for another. */
    private final Set<String> rejected;
    private final Set<String> unmet = new LinkedHashSet<>();
    private final List<String> evidence = new ArrayList<>();

    Judgement(StatementStore store, String version, ReportingKind kind, StatementRecord candidate, UUID readId) {
        this.store = store;
        this.version = version;
        this.kind = kind;
        this.candidate = candidate;
        List<StatementRecord> all = store.statements(candidate.companyId());
        this.statements = all.stream()
                .filter(one -> !one.id().equals(candidate.id()) && one.basis() == candidate.basis()
                        && one.months() == ANNUAL)
                .toList();
        this.readings = store.readings(candidate.companyId());
        this.own = readings.stream()
                .filter(one -> one.reading().readId().equals(readId))
                .findFirst()
                .orElseThrow();
        this.rejected = all.stream()
                .filter(one -> one.status() == StatementStatus.REJECTED)
                .map(this::sha256)
                .collect(Collectors.toSet());
    }

    Assessment assess() {
        if (!own.reading().readerVersion().equals(version)) {
            return new Assessment(List.of("another reader version read it"), List.of());
        }
        evidence.add("reader version " + version);
        read();
        history();
        anchored();
        figures();
        return new Assessment(List.copyOf(unmet), List.copyOf(evidence));
    }

    /** Conditions 1 and 2: the reading itself. */
    private void read() {
        require(kind != ReportingKind.INSURER, "insurers are not accepted automatically");
        require(own.reading().pagesFound(), "the pages were given, so their basis is not confirmed");
        require(own.clean(), "the reader reported a problem");
        require(own.reading().figures().stream().allMatch(PdfReading.Figure::agreed),
                "the two readings did not agree on every figure");
        require(StatementChecks.check(kind, basis(), amounts(candidate), previousAccepted()).isEmpty(),
                "a statement check does not pass");
    }

    /** Accepted data is never changed, and the owner's rejection stands. */
    private void history() {
        for (StatementRecord other : statements) {
            if (!other.periodEnd().equals(candidate.periodEnd())) {
                continue;
            }
            require(other.status() != StatementStatus.ACCEPTED, "a statement of this year is already accepted");
            require(other.status() != StatementStatus.REJECTED,
                    "the owner has rejected a statement of this year");
            require(other.origin() != StatementOrigin.PDF || other.revision() < candidate.revision()
                    || !sha256(other).equals(own.sha256()), "a newer reading of this file exists");
        }
    }

    /** Condition 3: the previous year column agrees with all that is known of that year. */
    private void anchored() {
        LocalDate before = candidate.periodEnd().minusYears(1);
        Set<Item> required = kind.requiredItems(basis());
        Map<Item, BigDecimal> previous = new EnumMap<>(Item.class);
        own.reading().figures().stream()
                .filter(figure -> figure.previous() != null)
                .forEach(figure -> previous.put(figure.item(), figure.previous()));
        for (Item item : Item.values()) {
            BigDecimal printed = previous.get(item);
            if (printed == null) {
                require(!required.contains(item), unconfirmed(item));
                continue;
            }
            Optional<String> source = witness(item, printed, before);
            require(!disagreed(item, printed, before), item.code() + ": the previous year differs from another source");
            require(source.isPresent() || !required.contains(item), unconfirmed(item));
            source.ifPresent(found -> evidence.add(item.code() + " previous year: agrees with " + found));
        }
    }

    private static String unconfirmed(Item item) {
        return "the previous year column of " + item.code() + " is not confirmed";
    }

    /** Conditions 4 and 5: every figure has a second witness and nothing disagrees. */
    private void figures() {
        Set<Item> inSum = StatementChecks.witnessed(kind, amounts(candidate).values());
        for (PdfReading.Figure figure : own.reading().figures()) {
            Item item = figure.item();
            require(!disagreed(item, figure.value(), candidate.periodEnd()),
                    item.code() + " differs from another reading");
            if (inSum.contains(item)) {
                evidence.add(item.code() + ": in a sum that holds");
            } else if (figure.summed() && figure.value().signum() != 0) {
                evidence.add(item.code() + ": in a section sum that holds");
            } else {
                Optional<String> source = reading(item, figure.value(), candidate.periodEnd());
                require(source.isPresent(), item.code() + " has no second witness");
                source.ifPresent(found -> evidence.add(item.code() + ": equals " + found));
            }
        }
    }

    /** An accepted statement or a reading of another file that gives this value for that year. */
    private Optional<String> witness(Item item, BigDecimal printed, LocalDate year) {
        return statements.stream()
                .filter(one -> one.periodEnd().equals(year) && one.status() == StatementStatus.ACCEPTED)
                .max(Comparator.comparingInt(StatementRecord::revision))
                .filter(this::mayAnchor)
                .filter(one -> value(one, item)
                        .filter(value -> !differs(item, printed, value, one.unitScale()))
                        .isPresent())
                .map(one -> "statement " + one.id())
                .or(() -> reading(item, printed, year));
    }

    private boolean mayAnchor(StatementRecord accepted) {
        String sha256 = sha256(accepted);
        if (sha256.equals(own.sha256()) || rejected.contains(sha256)) {
            return false;
        }
        // One the checks or the owner took from a PDF must not be a copy of this print either.
        return accepted.origin() != StatementOrigin.PDF || store.readOf(accepted.id())
                .flatMap(readId -> readings.stream()
                        .filter(one -> one.reading().readId().equals(readId))
                        .findFirst())
                .filter(one -> !copyOfOwn(one))
                .isPresent();
    }

    private boolean copyOfOwn(ReadEvidence other) {
        return PageFingerprint.copies(own.reading().pages(), other.reading().pages());
    }

    /**
     * A reading of another file with no problem reported: the next year's previous column, or the same
     * year's results filing against the annual report. A copy of this print is no witness, nor is a
     * file with a rejected statement.
     */
    private Optional<String> reading(Item item, BigDecimal printed, LocalDate year) {
        return readings.stream()
                .filter(one -> one.reading().basis() == basis() && !one.sha256().equals(own.sha256())
                        && one.reading().readerVersion().equals(version) && one.reading().pagesFound() && one.clean())
                .filter(one -> !rejected.contains(one.sha256()) && !copyOfOwn(one))
                .filter(one -> independent(one, year))
                .filter(one -> figure(one, item)
                        .filter(PdfReading.Figure::agreed)
                        .map(figure -> of(one, figure, year))
                        .filter(value -> !differs(item, printed, value, one.reading().unitScale()))
                        .isPresent())
                .map(one -> "the reading " + one.reading().readId() + " of document " + one.reading().documentId())
                .findFirst();
    }

    private boolean independent(ReadEvidence other, LocalDate year) {
        boolean paired = AutoAcceptance.pairs(own.kind(), other.kind());
        LocalDate end = other.reading().periodEnd();
        if (year.equals(candidate.periodEnd())) {
            return end.equals(year) ? paired : end.equals(year.plusYears(1));
        }
        // Of the year before: that year's own report, or this year's other filing.
        return end.equals(year) || end.equals(year.plusYears(1)) && paired;
    }

    /** Any statement or reading that gives another value for that year, whatever its standing. */
    private boolean disagreed(Item item, BigDecimal printed, LocalDate year) {
        boolean byStatement = statements.stream()
                .filter(one -> one.periodEnd().equals(year))
                // An earlier version's reading of this file is judged with the readings, not here.
                .filter(one -> one.origin() != StatementOrigin.PDF || !sha256(one).equals(own.sha256()))
                .anyMatch(one -> value(one, item)
                        .filter(value -> differs(item, printed, value, one.unitScale()))
                        .isPresent());
        return byStatement || readings.stream()
                .filter(one -> one != own && one.reading().basis() == basis())
                .filter(one -> !one.sha256().equals(own.sha256()) || one.reading().readerVersion().equals(version))
                .anyMatch(one -> figure(one, item)
                        .map(figure -> of(one, figure, year))
                        .filter(value -> differs(item, printed, value, one.reading().unitScale()))
                        .isPresent());
    }

    // The column of the reading that is of that year; null if neither is.
    private static BigDecimal of(ReadEvidence read, PdfReading.Figure figure, LocalDate year) {
        LocalDate end = read.reading().periodEnd();
        if (end.equals(year)) {
            return figure.value();
        }
        return end.equals(year.plusYears(1)) ? figure.previous() : null;
    }

    private boolean differs(Item item, BigDecimal printed, BigDecimal other, BigDecimal otherScale) {
        return Printed.differs(item, printed, own.reading().unitScale(), other, otherScale);
    }

    private static Optional<PdfReading.Figure> figure(ReadEvidence read, Item item) {
        return read.reading().figures().stream().filter(one -> one.item() == item).findFirst();
    }

    private static Optional<BigDecimal> value(StatementRecord statement, Item item) {
        return statement.figures().stream()
                .filter(figure -> figure.item().name().equals(item.name()))
                .map(FigureRecord::value)
                .findFirst();
    }

    private String sha256(StatementRecord statement) {
        return store.document(statement.documentId())
                .map(SourceDocument::sha256)
                .map(Objects::toString)
                .orElse("");
    }

    private Optional<Amounts> previousAccepted() {
        return statements.stream()
                .filter(one -> one.status() == StatementStatus.ACCEPTED
                        && one.periodEnd().isBefore(candidate.periodEnd()))
                .max(Comparator.comparing(StatementRecord::periodEnd)
                        .thenComparingInt(StatementRecord::revision))
                .map(Judgement::amounts);
    }

    private static Amounts amounts(StatementRecord statement) {
        Map<Item, BigDecimal> values = new EnumMap<>(Item.class);
        statement.figures()
                .forEach(figure -> values.put(Item.valueOf(figure.item().name()), figure.value()));
        return new Amounts(statement.unitScale(), values);
    }

    private Basis basis() {
        return Basis.valueOf(candidate.basis().name());
    }

    private void require(boolean met, String otherwise) {
        if (!met) {
            unmet.add(otherwise);
        }
    }
}
