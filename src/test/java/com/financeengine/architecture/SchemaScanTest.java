package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SchemaScanTest {

    // Paths are relative to the project root, which is Maven's working directory.
    private static final Path FIXTURES = Path.of("src/test/java/com/archfixture/schemascan");

    @Test
    void noModuleNamesAnotherModulesSchema() {
        assertThat(SchemaScan.violations(
                Path.of("src/main/java/com/financeengine"),
                Path.of("src/main/resources/db/migration")))
                .isEmpty();
    }

    @Test
    void foreignSchemasInSourcesAndMigrationsAreReported() {
        assertThat(SchemaScan.violations(FIXTURES, FIXTURES.resolve("db/migration")))
                .containsExactlyInAnyOrder(
                        "research/internal/ForeignSql.java: FROM marketdata.",
                        "research/internal/ForeignSql.java: Join filings.",
                        "research/internal/ForeignSql.java: INTO portfolio.",
                        "research/internal/ForeignSql.java: UPDATE engine.",
                        "research/internal/ForeignSql.java: table if not exists ai.",
                        "research/internal/ForeignSql.java: table if exists marketdata.",
                        "research/internal/ForeignSql.java: TABLE IF EXISTS filings.",
                        "research/internal/ForeignSql.java: truncate portfolio.",
                        "research/internal/ForeignSql.java: from \"engine\".",
                        "research/internal/ForeignSql.java: from \\\"ai\\\".",
                        "research/internal/ForeignSql.java: index nav_date on marketdata.",
                        "research/internal/ForeignSql.java: update only filings.",
                        "research/internal/ForeignSql.java: delete from research.score s using portfolio.",
                        "research/internal/CommaJoinSql.java: from research.score s, marketdata.",
                        "research/internal/CommaJoinSql.java: from totals,filings.",
                        "research/internal/CommaJoinSql.java: "
                                + "from research.score as s, research.shortlist l, \"portfolio\".",
                        "research/internal/CommaJoinSql.java: "
                                + "delete from research.score using research.shortlist l, engine.",
                        "research/internal/NextvalSql.java: nextval('marketdata.",
                        "research/internal/CurrvalSql.java: CURRVAL ( '\\\"filings\\\".",
                        "research/internal/SetvalSql.java: setval('portfolio.",
                        "research/internal/RegclassSql.java: 'engine.workflow_run'::regclass",
                        "research/internal/RegclassSql.java: '\"ai\".\"prompt\"' :: REGCLASS",
                        "web/internal/WebSql.java: from research.",
                        "marketdata/V1__foreign_reference.sql: references engine.",
                        "marketdata/V1__foreign_reference.sql: table ai.");
    }

    @Test
    void missingSourceRootFailsInsteadOfPassing() {
        assertThatThrownBy(() -> SchemaScan.violations(Path.of("no-such-directory"), FIXTURES))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
