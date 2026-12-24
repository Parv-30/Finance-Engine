package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.transaction.support.TransactionOperations;

/** A bank filing stored with the minority interest inside equity, then read again. */
class BankEquityRereadTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 25);

    @TempDir
    Path dataDir;

    private final MemoryStatementStore store = new MemoryStatementStore();

    @Test
    void readingAgainGivesARevisionWithoutTheWrongEquityForTheOwnerToAccept() throws IOException {
        Statements statements = statements();
        StatementRecord sound = statements.readXbrl(DOCUMENT).getFirst();
        // As stored before: capital and reserves taken as the owners' equity, and accepted.
        List<FigureRecord> wrong = new ArrayList<>(sound.figures());
        wrong.add(new FigureRecord(Item.EQUITY, new BigDecimal("900"), null, "Capital + ReservesAndSurplus", "End"));
        store.statements.set(0, new StatementRecord(sound.id(), COMPANY, sound.periodEnd(), sound.months(),
                sound.basis(), 1, sound.audited(), sound.currency(), sound.unitScale(), DOCUMENT, sound.origin(),
                sound.publishedOn(), sound.recordedAt(), StatementStatus.ACCEPTED, List.of(), null, wrong));

        List<StatementRecord> again = statements.readXbrl(DOCUMENT);

        assertThat(again).singleElement().satisfies(revision -> {
            assertThat(revision.revision()).isEqualTo(2);
            assertThat(revision.status()).isEqualTo(StatementStatus.HELD);
            assertThat(revision.holdReasons()).contains("equity may include minority interest");
            assertThat(revision.figures()).extracting(FigureRecord::item).doesNotContain(Item.EQUITY);
        });
        assertThat(statements.readXbrl(DOCUMENT)).isEmpty();

        statements.accept(again.getFirst().id(), "equity is not known");

        assertThat(statements.annual(COMPANY, Basis.CONSOLIDATED, AS_OF)).singleElement()
                .extracting(Statement::rupees)
                .satisfies(rupees -> assertThat(rupees).containsKey(Item.TOTAL_ASSETS).doesNotContainKey(Item.EQUITY));
    }

    private Statements statements() throws IOException {
        Path stored = Files.writeString(dataDir.resolve("stored.xml"), filing());
        store.addDocument(new SourceDocument(DOCUMENT, COMPANY, null, "x", DocumentKind.UNKNOWN), "a".repeat(64));
        Company bank = new Company(COMPANY, "Made Up Bank", Industry.BANK, ListingStatus.LISTED,
                List.of("INE000A01010"));
        Companies companies = new Companies() {
            @Override
            public List<Company> all() {
                return List.of(bank);
            }

            @Override
            public Optional<Company> company(UUID id) {
                return Optional.of(bank);
            }
        };
        Documents documents = Mockito.mock(Documents.class);
        Mockito.when(documents.content(DOCUMENT)).thenReturn(new DocumentContent(stored, "results.xml"));
        return new Statements(store, companies, Mockito.mock(CompanyAdmin.class), documents, dataDir,
                TransactionOperations.withoutTransaction(), new AutoAcceptance(store, ""),
                Clock.fixed(Instant.parse("2026-12-24T20:00:00Z"), ZoneOffset.UTC));
    }

    /** The sound filing with its equity line replaced by a bank's parts, the reserves overstated. */
    private static String filing() {
        return MadeFiling.sound()
                .replaceAll("<in-capmkt:EquityAttributableToOwnersOfParent [^\\n]*\\n", "")
                .replace("</xbrli:xbrl>", fact("Capital", "End", 100) + fact("ReservesAndSurplus", "End", 500)
                        + fact("ReserveExcludingRevaluationReserves", "Year", 450) + "</xbrli:xbrl>");
    }

    private static String fact(String tag, String context, long crores) {
        return "<in-capmkt:" + tag + " contextRef=\"" + context + "\" unitRef=\"INR\">" + crores + "0000000"
                + "</in-capmkt:" + tag + ">\n";
    }
}
