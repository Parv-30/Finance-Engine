package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.Companies;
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
        Statements statements = new Statements(store, companies, null, null, Path.of("unused"),
                TransactionOperations.withoutTransaction(), acceptance,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        return new Service(statements, statements);
    }
}
