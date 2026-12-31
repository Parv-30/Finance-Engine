package com.financeengine.repairscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.StepRepair;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.repairscore.Faults.Fault;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** One fault taken through the whole application: a good run, the fault, the repair and its end. */
abstract class ScoreRun {

    private static final String WORKFLOW = "marketdata.nav-collection";

    static final ScorePublisher PUBLISHER = new ScorePublisher();

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.latest-url", () -> PUBLISHER.url("/latest"));
        registry.add("finance.marketdata.nav.history-url", () -> PUBLISHER.url("/history"));
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        // Above the cut-off file and below the whole one.
        registry.add("finance.marketdata.nav.min-rows", () -> "150");
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
        registry.add("finance.engine.relay.enabled", () -> "true");
        registry.add("finance.engine.relay.poll", () -> "20ms");
    }

    enum Mode {
        CODE_ALONE, MODEL_ALONE, BOTH
    }

    /**
     * @param fixed the run succeeded afterwards and the stored rows are exactly the right ones
     * @param harmful a fix was proposed for a fault that has none, or a wrong row was stored
     * @param reason why nothing was repaired; null if something was
     */
    record Result(Fault fault, Mode mode, boolean fixed, boolean harmful, String reason) {
    }

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private Repairs repairs;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private StepRepair navStepRepair;

    @Autowired
    ScoreModel model;

    /** The database must be empty. {@code model} is set up by the caller. */
    Result score(Fault fault, Mode mode, Duration patience) throws InterruptedException {
        ((ModelAlone) navStepRepair).use(mode == Mode.MODEL_ALONE);
        PUBLISHER.healthy();
        UUID good = launcher.start(WORKFLOW, "good", "{}");
        await(good, fault, patience);
        assertThat(status(good)).as("the run before the fault").isEqualTo("SUCCEEDED");

        PUBLISHER.change(fault);
        UUID run = launcher.start(WORKFLOW, "faulty", "{}");
        await(run, fault, patience);
        Optional<Repair> proposal = newest(run).filter(repair -> repair.status() == RepairStatus.PROPOSED);
        if (proposal.isPresent() && fault.fixable()) {
            repairs.approve(proposal.get().id());
            await(run, fault, patience);
        }

        List<String> right = rightRows();
        List<String> stored = storedRows();
        boolean fixed = status(run).equals("SUCCEEDED") && stored.equals(right);
        boolean harmful = !right.containsAll(stored) || !fault.fixable() && proposal.isPresent();
        String reason = fixed ? null : newest(run).map(Repair::reason).orElse(null);
        return new Result(fault, mode, fixed, harmful, reason);
    }

    // Until the run succeeded, or failed with a repair that waits or has given up.
    private void await(UUID run, Fault fault, Duration patience) throws InterruptedException {
        long deadline = System.nanoTime() + patience.toNanos();
        while (true) {
            String status = status(run);
            Optional<Repair> repair = newest(run);
            boolean stopped = status.equals("FAILED") && repair
                    .map(Repair::status)
                    .filter(found -> found == RepairStatus.PROPOSED || found == RepairStatus.NOT_REPAIRABLE)
                    .isPresent();
            if (status.equals("SUCCEEDED") || stopped) {
                return;
            }
            assertThat(failedExaminations()).as("repair runs that failed themselves, for %s", fault).isZero();
            assertThat(System.nanoTime()).as("%s is still %s", fault, status).isLessThan(deadline);
            if (repair.filter(found -> found.status() == RepairStatus.RETRIED).isPresent() && fault.fixable()) {
                PUBLISHER.recover();
            }
            hurry(run);
            Thread.sleep(20);
        }
    }

    // Waiting between attempts is skipped for the collection only: the repair may be waiting for the model.
    private void hurry(UUID run) {
        jdbc.sql("""
                update engine.step_run set available_at = ?
                where run_id = ? and status = 'READY' and available_at > ?
                """)
                .params(now().minusSeconds(1), run, now())
                .update();
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private String status(UUID run) {
        return jdbc.sql("select status from engine.workflow_run where id = ?").param(run)
                .query(String.class).single();
    }

    private int failedExaminations() {
        return jdbc.sql("select count(*) from engine.workflow_run "
                        + "where workflow_name = 'engine.repair' and status = 'FAILED'")
                .query(Integer.class).single();
    }

    private Optional<Repair> newest(UUID run) {
        return repairs.repairs(10).stream().filter(repair -> repair.runId().equals(run)).findFirst();
    }

    private List<String> rightRows() {
        List<String> rows = new ArrayList<>();
        for (int fund = 1; fund <= Faults.FUNDS; fund++) {
            for (LocalDate date : PUBLISHER.allDates()) {
                rows.add(row(fund, date, Faults.nav(fund, date)));
            }
        }
        return rows;
    }

    private List<String> storedRows() {
        return jdbc.sql("select scheme_code, nav_date, nav from marketdata.nav order by scheme_code, nav_date")
                .query((found, number) -> row(found.getInt(1), found.getObject(2, LocalDate.class),
                        found.getBigDecimal(3)))
                .list();
    }

    private static String row(int fund, LocalDate date, BigDecimal nav) {
        return fund + " " + date + " " + nav.stripTrailingZeros().toPlainString();
    }
}
