package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.SheetImportReport;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementConflictException;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** The made-up worked example, against the database. */
@DatabaseTest
@TestPropertySource(properties = "finance.filings.data-dir=target/statement-it")
class StatementsIT {

    private static final Path INBOX = Path.of("target/statement-it/inbox");
    private static final LocalDate LATE = LocalDate.of(2100, 1, 1);

    @Autowired
    private StatementReview review;

    @Autowired
    private Financials financials;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private JdbcClient jdbc;

    private UUID company;

    @BeforeEach
    void seed() throws IOException {
        company = companies.add(new CompanyDraft("Made Up", Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin("XX0000000001", null), new CompanyIsin("INE000A01010", null)))).id();
        for (int i = 0; i < 3; i++) {
            jdbc.sql("""
                    insert into filings.document
                        (id, company_id, sha256, source, original_name, kind, status, first_seen_at, stored_at)
                    values (gen_random_uuid(), ?, ?, 'INBOX', 'made-up.pdf', 'ANNUAL_REPORT', 'STORED',
                        now(), now())
                    """)
                    .params(company, "a".repeat(63) + i)
                    .update();
        }
        Files.createDirectories(INBOX);
        try (InputStream sheet = StatementsIT.class.getResourceAsStream("/filings/sheet/general-example.csv")) {
            Files.writeString(INBOX.resolve("general.csv"),
                    new String(sheet.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void theExampleIsStoredOnceAndReadBack() {
        assertThat(review.importSheets()).isEqualTo(new SheetImportReport(3, 0, 0, List.of()));
        assertThat(review.importSheets()).isEqualTo(new SheetImportReport(0, 3, 0, List.of()));

        List<Statement> annual = financials.annual(company, com.financeengine.filings.api.Basis.CONSOLIDATED, LATE);

        assertThat(annual).extracting(Statement::periodEnd).containsExactly(
                LocalDate.of(2023, 3, 31), LocalDate.of(2025, 3, 31), LocalDate.of(2026, 3, 31));
        assertThat(annual.get(2).rupees().get(com.financeengine.filings.api.Item.PROFIT_AFTER_TAX))
                .isEqualByComparingTo("1728000000");
        assertThat(review.statements(company, 10)).hasSize(3);
        assertThat(financials.hasHeld(company)).isFalse();
    }

    @Test
    void anXbrlDocumentIsStoredOnceWithTagsAndContextsAndNoPage() throws Exception {
        byte[] filing = MadeFiling.sound().getBytes(StandardCharsets.UTF_8);
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(filing));
        Files.write(INBOX.resolveSibling(sha256), filing);
        UUID document = document(sha256, "2026-01-02T00:00:00Z");

        List<StatementRecord> created = review.readXbrl(document);

        assertThat(created).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(StatementStatus.ACCEPTED);
            assertThat(statement.origin()).isEqualTo(StatementOrigin.XBRL);
            assertThat(statement.documentId()).isEqualTo(document);
        });
        assertThat(review.statements(company, 10).get(0).figures()).isNotEmpty().allSatisfy(figure -> {
            assertThat(figure.page()).isNull();
            assertThat(figure.tag()).isNotBlank();
            assertThat(figure.context()).isNotBlank();
        });
        assertThat(review.readXbrl(document)).isEmpty();
    }

    @Test
    void aRejectedStatementIsKeptAndNeverRead() throws IOException {
        Path file = INBOX.resolve("general.csv");
        Files.writeString(file, Files.readString(file).replace("total_assets,1500", "total_assets,1600"));
        review.importSheets();
        UUID held = review.held(10).get(0).id();

        StatementRecord rejected = review.reject(held, null);

        assertThat(rejected.status()).isEqualTo(StatementStatus.REJECTED);
        assertThat(rejected.decisionNote()).isNull();
        assertThat(review.held(10)).isEmpty();
        assertThat(financials.hasHeld(company)).isFalse();
        assertThat(financials.annual(company, com.financeengine.filings.api.Basis.CONSOLIDATED, LATE)).hasSize(2);
        assertThatThrownBy(() -> review.accept(held, "late")).isInstanceOf(StatementConflictException.class);
    }

    @Test
    void aLaterCopyOfADocumentDoesNotTakeThePlaceOfTheFirst() {
        review.importSheets();
        for (int i = 0; i < 3; i++) {
            document("a".repeat(63) + i, "2099-01-01T00:00:00Z");
        }

        assertThat(review.importSheets()).isEqualTo(new SheetImportReport(0, 3, 0, List.of()));
    }

    private UUID document(String sha256, String storedAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, url, original_name, kind, status, first_seen_at, stored_at)
                values (?, ?, ?, 'SITE', ?, 'results.xml', 'FINANCIAL_RESULTS', 'STORED', ?::timestamptz,
                    ?::timestamptz)
                """)
                .params(id, company, sha256, "https://investor.example/" + id, storedAt, storedAt)
                .update();
        return id;
    }

    @Test
    void aHeldStatementKeepsItsReasonsAndTheDecision() throws IOException {
        Path file = INBOX.resolve("general.csv");
        Files.writeString(file, Files.readString(file).replace("total_assets,1500", "total_assets,1600"));

        assertThat(review.importSheets().held()).isEqualTo(1);
        StatementRecord held = review.held(10).get(0);
        assertThat(held.holdReasons()).hasSize(1);
        assertThat(financials.hasHeld(company)).isTrue();

        StatementRecord accepted = review.accept(held.id(), "as printed");

        assertThat(accepted.status()).isEqualTo(StatementStatus.ACCEPTED);
        assertThat(accepted.holdReasons()).isEqualTo(held.holdReasons());
        assertThat(accepted.decisionNote()).isEqualTo("as printed");
        assertThat(accepted.figures()).isEqualTo(held.figures());
        assertThat(financials.annual(company, com.financeengine.filings.api.Basis.CONSOLIDATED, LATE)).hasSize(3);
    }
}
