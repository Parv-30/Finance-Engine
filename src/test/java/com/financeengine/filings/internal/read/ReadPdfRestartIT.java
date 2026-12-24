package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** The steps run by hand, with no workers, as a killed and repeated step would run them. */
@DatabaseTest
class ReadPdfRestartIT {

    private static final LocalDate END = LocalDate.of(2025, 3, 31);

    @TempDir
    private static Path data;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.filings.data-dir", data::toString);
        registry.add("finance.engine.workers.enabled", () -> "false");
    }

    @Autowired
    private Reads reads;

    @Autowired
    private List<WorkflowDefinition> workflows;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    private UUID document;

    @BeforeEach
    void seed() throws IOException {
        UUID company = companies.add(new CompanyDraft(ReportPdf.COMPANY, Industry.GENERAL, ListingStatus.LISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        String sha256 = "b".repeat(64);
        ReportPdf.save(data.resolve(sha256));
        assertThat(Files.exists(data.resolve(sha256))).isTrue();
        document = UUID.randomUUID();
        jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, original_name, kind, status, first_seen_at, stored_at)
                values (?, ?, ?, 'INBOX', 'made-up.pdf', 'ANNUAL_REPORT', 'STORED', now(), now())
                """)
                .params(document, company, sha256)
                .update();
    }

    @Test
    void theWorkflowIsNeverScheduledOrRepaired() {
        assertThat(workflow().schedule()).isEmpty();
        assertThat(workflow().aiRepairAllowed()).isFalse();
        assertThat(workflow().steps()).extracting(StepDefinition::name).containsExactly("read", "check");
    }

    @Test
    void stepsRunTwiceLeaveOneStatementAndOneSetOfLines() throws Exception {
        ReadStarted started = reads.start(document, END, Basis.STANDALONE, null);
        String input = "{\"readId\":\"" + started.readId() + "\"}";

        // Killed before completion: nothing was written.
        step(0, started, input);
        assertThat(count("filings.read_line")).isZero();

        StepResult read = step(0, started, input);
        apply(read);
        int lines = count("filings.read_line");
        apply(read);
        assertThat(count("filings.read_line")).isEqualTo(lines).isPositive();

        step(1, started, read.outputJson());
        assertThat(count("filings.statement")).isZero();
        StepResult check = step(1, started, read.outputJson());
        apply(check);
        apply(check);

        assertThat(count("filings.statement")).isEqualTo(1);
        assertThat(reads.read(started.readId()).read().status()).isEqualTo(ReadStatus.HELD);
    }

    @Test
    void oneReadMayBeUnfinishedUntilItsRunHasFailed() {
        ReadStarted first = reads.start(document, END, Basis.STANDALONE, null);
        assertThatThrownBy(() -> reads.start(document, END, Basis.STANDALONE, null))
                .isInstanceOf(ReadConflictException.class);

        jdbc.sql("update engine.workflow_run set status = 'FAILED' where id = ?").param(first.runId()).update();

        assertThat(reads.read(first.readId()).read().status()).isEqualTo(ReadStatus.FAILED);
        ReadStarted second = reads.start(document, END, Basis.STANDALONE, null);
        assertThat(reads.read(second.readId()).read().status()).isEqualTo(ReadStatus.QUEUED);
        assertThat(reads.read(first.readId()).read().status()).isEqualTo(ReadStatus.FAILED);
    }

    private WorkflowDefinition workflow() {
        return workflows.stream().filter(one -> one.name().equals("filings.read-pdf")).findFirst().orElseThrow();
    }

    private StepResult step(int index, ReadStarted started, String input) throws Exception {
        StepDefinition step = workflow().steps().get(index);
        return step.handler().execute(
                new StepContext(started.runId(), step.name(), 1, started.runId() + ":" + step.name(), input));
    }

    private void apply(StepResult result) {
        transaction.executeWithoutResult(status -> result.writes().run());
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Integer.class).single();
    }
}
