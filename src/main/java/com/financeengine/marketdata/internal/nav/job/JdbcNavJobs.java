package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobNotAllowedException;
import com.financeengine.marketdata.api.NavJobNotFoundException;
import com.financeengine.marketdata.api.NavJobScope;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.workflow.NavProperties;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class JdbcNavJobs implements NavJobs {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JobTables tables;
    private final WorkflowLauncher launcher;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final NavProperties properties;

    JdbcNavJobs(JobTables tables, WorkflowLauncher launcher, PlatformTransactionManager transactions, Clock clock,
            NavProperties properties) {
        this.tables = tables;
        this.launcher = launcher;
        this.transaction = new TransactionTemplate(transactions);
        this.clock = clock;
        this.properties = properties;
    }

    @Override
    public UUID start(NavJobKind kind) {
        if (kind == NavJobKind.BACKFILL) {
            throw new NavJobNotAllowedException("A backfill needs the date it goes back to");
        }
        return start(NavReloadWorkflow.NAME, id -> tables.add(id, kind, clock.instant()));
    }

    @Override
    public UUID startBackfill(LocalDate targetFrom) {
        Objects.requireNonNull(targetFrom, "targetFrom");
        return startBackfill(targetFrom, NavJobScope.HELD);
    }

    @Override
    public UUID startDirectGrowthBackfill() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), properties.zone());
        // Five years of returns need a price on or just before the day five years back.
        return startBackfill(today.minusYears(5).minusDays(14), NavJobScope.DIRECT_GROWTH);
    }

    private UUID startBackfill(LocalDate targetFrom, NavJobScope scope) {
        if (!properties.backfillEnabled()) {
            throw new NavJobNotAllowedException("Backfill is switched off");
        }
        return start(NavBackfillWorkflow.NAME, id -> {
            if (tables.coverage().isEmpty()) {
                throw new NavJobNotAllowedException(
                        "No NAV history has been collected yet; run the daily collection first");
            }
            boolean added = tables.addBackfill(id, targetFrom, scope, clock.instant());
            // So that the closing reload fills them without asking the publisher again.
            if (added && scope == NavJobScope.DIRECT_GROWTH) {
                tables.markFollowedOnlyFilesForDirectGrowth();
            }
            return added;
        });
    }

    // One transaction, so that there is no job without its first run. Only one job at a time: a
    // backfill ends by starting a reload, and a reload beside it would not see all its files.
    private UUID start(String workflow, Predicate<UUID> add) {
        var first = new JobStep(UUID.randomUUID(), 1);
        transaction.executeWithoutResult(status -> {
            tables.lockAll();
            if (tables.anyUnfinished() || !add.test(first.jobId())) {
                throw new NavJobNotAllowedException("A job is unfinished");
            }
            launcher.start(workflow, first.runKey(), JSON.writeValueAsString(first));
        });
        return first.jobId();
    }

    @Override
    public List<NavJob> jobs() {
        return tables.newest(MAX_LISTED);
    }

    @Override
    public void cancel(UUID id) {
        transaction.executeWithoutResult(status -> {
            NavJob job = tables.lock(id).orElseThrow(() -> new NavJobNotFoundException(id));
            if (job.status() != NavJobStatus.RUNNING) {
                throw new NavJobNotAllowedException("The job is not running");
            }
            tables.setStatus(id, NavJobStatus.CANCELLED);
        });
    }
}
