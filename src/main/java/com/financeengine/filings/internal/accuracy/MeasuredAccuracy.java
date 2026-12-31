package com.financeengine.filings.internal.accuracy;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.Accuracy;
import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.ReadEvidence;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.SourceDocument;
import com.financeengine.filings.internal.statement.StatementStore;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A dry run of automatic acceptance over every stored reading of a year that XBRL gives, with all
 * that is known of that year kept from the rule, so that nothing marks its own answer.
 *
 * <p>Coverage is judged with all else that is held and no XBRL. The wrong figures are sought more
 * widely, so that they are overstated rather than missed: over any choice of the other files, which
 * stands for any order they could have arrived in, and also with the XBRL of other years.
 *
 * <p>What was read is counted against every file whose answer is known: a file a version has not read
 * is all missing, so that reading less never looks like reading better.
 */
class MeasuredAccuracy implements Accuracy {

    private static final int ANNUAL = 12;
    // The holds Statements gives. XBRL that shows the checks wrong is the answer whatever else holds it,
    // unless it is of another company.
    private static final String DIFFERS_FROM_CHECKS = "differs from the statement the checks accepted";
    private static final Set<String> ANOTHER_COMPANY = Set.of("the file is of another company's ISIN",
            "the file names no ISIN and its symbol is not the company's");

    private final Companies companies;
    private final Reads reads;
    private final StatementStore store;
    private final String currentVersion;
    private final String switchedOnVersion;

    MeasuredAccuracy(Companies companies, Reads reads, StatementStore store, String currentVersion,
            String switchedOnVersion) {
        this.companies = companies;
        this.reads = reads;
        this.store = store;
        this.currentVersion = currentVersion;
        this.switchedOnVersion = switchedOnVersion.strip();
    }

    @Override
    public AccuracyReport report() {
        Map<UUID, SourceDocument> documents = new HashMap<>();
        List<ReadRecord> all = reads.reads(Integer.MAX_VALUE);
        all.forEach(read -> store.document(read.documentId())
                .ifPresent(document -> documents.put(read.documentId(), document)));
        Map<String, Tally> tallies = new HashMap<>();
        Map<FileKey, Answer> seen = new LinkedHashMap<>();
        Set<FileKey> measured = new HashSet<>();
        Set<YearKey> held = new HashSet<>();
        List<Company> followed = companies.all();
        for (Company company : followed) {
            measure(company, all, documents, tallies, seen, measured, held);
        }
        Set<FileKey> unread = new HashSet<>(seen.keySet());
        unread.removeAll(measured);
        List<AccuracyReport.Version> versions = tallies.keySet()
                .stream()
                .sorted(Comparator.comparing((String version) -> !version.equals(currentVersion))
                        .thenComparing(Comparator.reverseOrder()))
                .map(version -> tallies.get(version).report(version, followed, seen))
                .toList();
        return new AccuracyReport(currentVersion, switchedOnVersion, unread.size(), held.size(), versions);
    }

    /** @param reads newest first */
    private void measure(Company company, List<ReadRecord> reads, Map<UUID, SourceDocument> documents,
            Map<String, Tally> tallies, Map<FileKey, Answer> seen, Set<FileKey> measured, Set<YearKey> held) {
        List<StatementRecord> statements = store.statements(company.id());
        Map<YearKey, StatementRecord> keys = answerKeys(company, statements);
        statements.stream()
                .filter(one -> isAnnualXbrl(one) && one.status() == StatementStatus.HELD)
                .map(one -> new YearKey(company.id(), one.periodEnd(), one.basis()))
                .filter(year -> !keys.containsKey(year))
                .forEach(held::add);
        if (keys.isEmpty()) {
            return;
        }
        List<ReadEvidence> readings = store.readings(company.id());
        Map<UUID, ReadEvidence> byRead = readings.stream()
                .collect(Collectors.toMap(one -> one.reading().readId(), Function.identity()));
        Set<UUID> takenByChecks = statements.stream()
                .filter(one -> one.acceptedBy() == AcceptedBy.CHECKS)
                .map(StatementRecord::id)
                .collect(Collectors.toSet());
        ReportingKind kind = ReportingKind.valueOf(company.industry().name());
        for (ReadRecord read : reads) {
            SourceDocument document = documents.get(read.documentId());
            YearKey year = new YearKey(company.id(), read.periodEnd(), read.basis());
            StatementRecord key = keys.get(year);
            if (key == null || document == null || !document.companyId().equals(company.id())) {
                continue;
            }
            FileKey file = new FileKey(document.sha256(), year);
            seen.put(file, new Answer(company, key));
            ReadEvidence evidence = byRead.get(read.id());
            if (!finished(read, evidence)) {
                continue;
            }
            measured.add(file);
            Tally tally = tallies.computeIfAbsent(read.readerVersion(), version -> new Tally());
            tally.statement(company, year, key);
            tally.reading(company, file, key, evidence);
            if (evidence == null) {
                continue;
            }
            boolean byChecks = read.statementId() != null && takenByChecks.contains(read.statementId());
            List<StatementRecord> otherYears = statements.stream()
                    .filter(one -> one.basis() != read.basis() || !one.periodEnd().equals(read.periodEnd()))
                    .toList();
            List<StatementRecord> withoutXbrl = otherYears.stream()
                    .filter(one -> one.origin() != StatementOrigin.XBRL)
                    .toList();
            DryRun run = new DryRun(store, kind, company, read, evidence);
            boolean covered = byChecks || run.accepts(withoutXbrl, readings);
            if (covered) {
                tally.accepted(year, key, evidence.reading());
            }
            if (covered || run.couldAccept(withoutXbrl, readings) || run.couldAccept(otherYears, readings)) {
                tally.judged(company, year, key, evidence.reading(), byChecks);
            }
        }
    }

    // A read that found nothing keeps no reading, and counts as all missing.
    private static boolean finished(ReadRecord read, ReadEvidence evidence) {
        return read.readerVersion() != null && (evidence != null || read.status() == ReadStatus.NOTHING);
    }

    private static Map<YearKey, StatementRecord> answerKeys(Company company, List<StatementRecord> statements) {
        return statements.stream()
                .filter(one -> isAnnualXbrl(one) && isAnswer(one))
                .collect(Collectors.toMap(one -> new YearKey(company.id(), one.periodEnd(), one.basis()),
                        Function.identity(),
                        (one, other) -> one.revision() > other.revision() ? one : other));
    }

    private static boolean isAnnualXbrl(StatementRecord statement) {
        return statement.origin() == StatementOrigin.XBRL && statement.months() == ANNUAL;
    }

    private static boolean isAnswer(StatementRecord xbrl) {
        return xbrl.status() == StatementStatus.ACCEPTED || xbrl.status() == StatementStatus.HELD
                && xbrl.holdReasons().contains(DIFFERS_FROM_CHECKS)
                && xbrl.holdReasons().stream().noneMatch(ANOTHER_COMPANY::contains);
    }

    /** One result: a company's year on one basis. */
    record YearKey(UUID companyId, java.time.LocalDate periodEnd, com.financeengine.filings.api.Basis basis) {
    }

    record FileKey(String sha256, YearKey year) {
    }

    /** What a file should have been read as. */
    record Answer(Company company, StatementRecord key) {
    }
}
