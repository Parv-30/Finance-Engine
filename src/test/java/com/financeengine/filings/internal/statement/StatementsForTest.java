package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.StatementReview;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.transaction.support.TransactionOperations;

/** The statement service over a memory store, for tests of other packages. */
public final class StatementsForTest {

    public record Service(PdfStatements pdf, StatementReview review) {
    }

    private StatementsForTest() {
    }

    public static Service of(MemoryStatementStore store, Companies companies, Acceptance acceptance) {
        return of(store, companies, acceptance, null);
    }

    public static Service of(MemoryStatementStore store, Companies companies, Acceptance acceptance,
            Documents documents) {
        Statements statements = new Statements(store, companies, null, documents, Path.of("unused"),
                TransactionOperations.withoutTransaction(), acceptance,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        return new Service(statements, statements);
    }

    /** A sound consolidated filing of the year to 31 March 2025, in crores, of ISIN INE000A01010. */
    public static String soundXbrl() {
        return MadeFiling.sound();
    }
}
