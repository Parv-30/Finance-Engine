package com.financeengine.filings.internal.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.InboxReport;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidDocumentException;
import com.financeengine.filings.api.ListingStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

class OwnerDocumentsTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final String ISIN = "XX0000000001";
    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path dataDir;

    private final MemoryDocumentStore store = new MemoryDocumentStore();
    private OwnerDocuments documents;
    private Path inbox;

    @BeforeEach
    void start() throws IOException {
        Company company = new Company(COMPANY, "Made Up", Industry.GENERAL, ListingStatus.LISTED, List.of(ISIN));
        Companies companies = new Companies() {
            @Override
            public List<Company> all() {
                return List.of(company);
            }

            @Override
            public Optional<Company> company(UUID id) {
                return all().stream().filter(one -> one.id().equals(id)).findFirst();
            }
        };
        documents = new OwnerDocuments(companies, store,
                new DocumentFiles(dataDir, DataSize.ofBytes(20), CLOCK), id -> Set.of("investor.example"), CLOCK);
        inbox = Files.createDirectory(dataDir.resolve("inbox"));
    }

    @Test
    void anInboxFileNamedByIsinIsStoredByHashAndLeftInPlace() throws IOException {
        Path file = put(ISIN + "_report 2026.PDF", "made up");

        InboxReport report = documents.scanInbox();

        assertThat(report).isEqualTo(new InboxReport(1, 0, List.of()));
        assertThat(file).exists();
        DocumentRecord document = store.all().getFirst();
        assertThat(document.source()).isEqualTo(DocumentSource.INBOX);
        assertThat(document.status()).isEqualTo(DocumentStatus.STORED);
        assertThat(document.originalName()).isEqualTo(ISIN + "_report 2026.PDF");
        assertThat(document.companyId()).isEqualTo(COMPANY);
        assertThat(dataDir.resolve(document.sha256())).hasContent("made up");
    }

    @Test
    void aSecondScanOrTheSameContentAddsNothing() throws IOException {
        put(ISIN + "_a.pdf", "made up");
        put(ISIN + "_copy.pdf", "made up");
        documents.scanInbox();

        InboxReport again = documents.scanInbox();

        assertThat(again).isEqualTo(new InboxReport(0, 2, List.of()));
        assertThat(store.all()).hasSize(1);

        // A changed file is a new document.
        put(ISIN + "_a.pdf", "changed");
        assertThat(documents.scanInbox().added()).isEqualTo(1);
        assertThat(store.all()).hasSize(2);
    }

    @Test
    void whatCannotBeTakenIsRefusedWithItsReason() throws IOException {
        put("report.pdf", "x");
        put("XX0000000009_a.pdf", "x");
        put(ISIN + "_a.csv", "x");
        put(ISIN + "_big.pdf", "x".repeat(21));
        put(ISIN + "_empty.pdf", "");
        Files.createDirectory(inbox.resolve("folder"));

        InboxReport report = documents.scanInbox();

        assertThat(report.added()).isZero();
        assertThat(report.refused()).extracting(InboxReport.Refused::file).containsExactly(
                ISIN + "_a.csv", ISIN + "_big.pdf", ISIN + "_empty.pdf", "XX0000000009_a.pdf", "folder",
                "report.pdf");
        assertThat(report.refused()).extracting(InboxReport.Refused::reason).allSatisfy(
                reason -> assertThat(reason).isNotBlank());
        assertThat(store.all()).isEmpty();
        try (var files = Files.list(dataDir)) {
            assertThat(files).containsExactly(inbox);
        }
    }

    @Test
    void aMissingInboxIsEmptyAndOldPartFilesAreRemoved() throws IOException {
        Files.delete(inbox);
        Path old = Files.writeString(dataDir.resolve("inbox-1.part"), "x");
        Path download = Files.writeString(dataDir.resolve("download-1.part"), "x");
        Path other = Files.writeString(dataDir.resolve("other.part"), "x");
        for (Path file : List.of(old, download, other)) {
            Files.setLastModifiedTime(file, FileTime.from(NOW.minus(Duration.ofHours(2))));
        }

        assertThat(documents.scanInbox()).isEqualTo(new InboxReport(0, 0, List.of()));

        assertThat(old).doesNotExist();
        assertThat(download).doesNotExist();
        assertThat(other).exists();
    }

    @Test
    void theOwnerSetsTheKindAndThePublicationDate() throws IOException {
        put(ISIN + "_a.pdf", "made up");
        documents.scanInbox();
        UUID id = store.all().getFirst().id();

        DocumentRecord changed = documents.update(id,
                new DocumentUpdate(DocumentKind.ANNUAL_REPORT, LocalDate.of(2026, 6, 1), null));

        assertThat(changed.kind()).isEqualTo(DocumentKind.ANNUAL_REPORT);
        assertThat(changed.publishedOn()).isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(documents.documents(COMPANY, 10)).containsExactly(changed);
        assertThatThrownBy(() -> documents.update(id,
                new DocumentUpdate(DocumentKind.OTHER, LocalDate.of(2027, 1, 1), null)))
                .isInstanceOf(InvalidDocumentException.class);
        assertThatThrownBy(() -> documents.update(id, new DocumentUpdate(null, null, null)))
                .isInstanceOf(InvalidDocumentException.class);
        // A stored document's address is where it came from.
        assertThatThrownBy(() -> documents.update(id,
                new DocumentUpdate(DocumentKind.OTHER, null, "https://investor.example/a.pdf")))
                .isInstanceOf(DocumentConflictException.class);
        assertThatThrownBy(() -> documents.update(UUID.randomUUID(),
                new DocumentUpdate(DocumentKind.OTHER, null, null)))
                .isInstanceOf(DocumentNotFoundException.class);
    }

    @Test
    void aDirectAddressIsListedOnceAndOnlyOnAnApprovedHost() {
        DocumentRecord added = documents.addAddress(COMPANY, "https://investor.example/f/a.pdf");

        assertThat(added.status()).isEqualTo(DocumentStatus.LISTED);
        assertThat(added.originalName()).isEqualTo("a.pdf");
        assertThat(documents.addAddress(COMPANY, "https://investor.example/f/a.pdf")).isEqualTo(added);
        assertThat(documents.update(added.id(),
                new DocumentUpdate(DocumentKind.OTHER, null, "https://investor.example/f/b.pdf")).url())
                .isEqualTo("https://investor.example/f/b.pdf");
        // Not given means unchanged.
        assertThat(documents.update(added.id(), new DocumentUpdate(DocumentKind.OTHER, null, null)).url())
                .isEqualTo("https://investor.example/f/b.pdf");
        for (String url : new String[] {null, "http://investor.example/a.pdf", "https://other.example/a.pdf",
            "nonsense"}) {
            assertThatThrownBy(() -> documents.addAddress(COMPANY, url)).isInstanceOf(InvalidDocumentException.class);
        }
        assertThatThrownBy(() -> documents.addAddress(UUID.randomUUID(), "https://investor.example/a.pdf"))
                .isInstanceOf(CompanyNotFoundException.class);
    }

    @Test
    void onlyAStoredDocumentHasContent() throws IOException {
        put(ISIN + "_a.pdf", "made up");
        documents.scanInbox();

        assertThat(documents.content(store.all().getFirst().id()).file()).hasContent("made up");
        DocumentRecord listed = documents.addAddress(COMPANY, "https://investor.example/b.pdf");
        assertThatThrownBy(() -> documents.content(listed.id())).isInstanceOf(DocumentConflictException.class);
        assertThatThrownBy(() -> documents.content(UUID.randomUUID())).isInstanceOf(DocumentNotFoundException.class);
        assertThatThrownBy(() -> documents.documents(COMPANY, 0)).isInstanceOf(InvalidDocumentException.class);
    }

    private Path put(String name, String content) throws IOException {
        return Files.writeString(inbox.resolve(name), content);
    }
}
