package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.InboxReport;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.SheetImportReport;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteRegister;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Remembers what it was asked, and answers with made-up records. */
class StandInFilings implements SiteRegister, Documents, StatementReview {

    static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final String SHA = "a".repeat(64);
    private static final Instant AT = Instant.parse("2025-05-02T03:04:05Z");

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    boolean noSite;
    Path file;
    String name = "report.pdf";

    @Override
    public Optional<Site> site(UUID companyId) {
        take(companyId);
        return noSite ? Optional.empty() : Optional.of(new Site(companyId, "https://example.test/investors",
                List.of("files.example.test"), null, null, null, null, null, SiteState.ACTIVE, null));
    }

    @Override
    public Site save(UUID companyId, SiteDraft site) {
        take(companyId, site);
        return new Site(companyId, site.listingUrl(), site.documentHosts(), site.termsUrl(), site.termsReadOn(),
                site.termsNote(), site.verdict(), site.riskAcceptedOn(), SiteState.ACTIVE, null);
    }

    @Override
    public UUID collect(UUID companyId) {
        take(companyId);
        return OTHER;
    }

    @Override
    public List<DocumentRecord> documents(UUID companyId, int limit) {
        take(companyId, limit);
        return List.of(document(ID));
    }

    @Override
    public DocumentRecord update(UUID id, DocumentUpdate update) {
        take(id, update);
        return document(id);
    }

    @Override
    public DocumentRecord addAddress(UUID companyId, String url) {
        take(companyId, url);
        return document(ID);
    }

    @Override
    public DocumentContent content(UUID id) {
        take(id);
        return new DocumentContent(file, name);
    }

    @Override
    public InboxReport scanInbox() {
        take("scan");
        return new InboxReport(2, 1, List.of(new InboxReport.Refused("x.txt", "No company has this ISIN")));
    }

    @Override
    public SheetImportReport importSheets() {
        take("sheets");
        return new SheetImportReport(3, 2, 1,
                List.of(new SheetImportReport.Rejected("s.csv", List.of("line 1: not the sheet header"))));
    }

    @Override
    public List<StatementRecord> readXbrl(UUID documentId) {
        take(documentId);
        return List.of(statement(StatementStatus.HELD));
    }

    @Override
    public List<StatementRecord> statements(UUID companyId, int limit) {
        take(companyId, limit);
        return List.of(statement(StatementStatus.ACCEPTED));
    }

    @Override
    public List<StatementRecord> held(int limit) {
        take(limit);
        return List.of(statement(StatementStatus.HELD));
    }

    @Override
    public StatementRecord accept(UUID id, String note) {
        take(id, note);
        return statement(StatementStatus.ACCEPTED);
    }

    @Override
    public StatementRecord reject(UUID id, String note) {
        take(id, note);
        return statement(StatementStatus.REJECTED);
    }

    private void take(Object... values) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(Arrays.asList(values));
    }

    private static DocumentRecord document(UUID id) {
        return new DocumentRecord(id, ID, SHA, DocumentSource.INBOX, null, "report.pdf", DocumentKind.UNKNOWN,
                DocumentStatus.STORED, null, AT, AT, null);
    }

    private static StatementRecord statement(StatementStatus status) {
        return new StatementRecord(ID, ID, LocalDate.of(2025, 3, 31), 12, Basis.STANDALONE, 1, null, "INR",
                new BigDecimal("1E+7"), OTHER, StatementOrigin.SHEET, null, AT, status, List.of("a reason"), null,
                List.of(new FigureRecord(Item.REVENUE, new BigDecimal("1E+3"), 4, null, null)),
                status == StatementStatus.ACCEPTED ? AcceptedBy.CHECKS : null,
                status == StatementStatus.ACCEPTED ? List.of("some evidence") : List.of());
    }
}
