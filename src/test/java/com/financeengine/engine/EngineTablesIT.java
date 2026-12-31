package com.financeengine.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class EngineTablesIT {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void createsTheEngineTables() {
        assertThat(strings("""
                select tablename from pg_tables
                where schemaname = 'engine' and tablename <> 'flyway_schema_history'
                """))
                .containsExactlyInAnyOrder("workflow_run", "step_run", "step_attempt", "outbox", "event_delivery",
                        "repair");
    }

    @Test
    void workflowRunColumns() {
        assertThat(columns("workflow_run")).containsExactly(
                "id uuid", "workflow_name text", "workflow_version integer", "run_key text", "status text",
                "input text", "trace_id text", "created_at timestamptz", "finished_at timestamptz null");
    }

    @Test
    void stepRunColumns() {
        assertThat(columns("step_run")).containsExactly(
                "id uuid", "run_id uuid", "step_name text", "seq integer", "status text", "attempt integer",
                "available_at timestamptz", "lease_owner text null", "lease_token uuid null",
                "lease_expires_at timestamptz null", "input text", "output text null", "last_error text null",
                "created_at timestamptz", "finished_at timestamptz null", "exception_type text null");
    }

    @Test
    void stepAttemptColumns() {
        assertThat(columns("step_attempt")).containsExactly(
                "step_run_id uuid", "lease_token uuid", "attempt integer", "worker_id text",
                "started_at timestamptz", "finished_at timestamptz null", "outcome text null", "error text null");
    }

    @Test
    void outboxColumns() {
        assertThat(columns("outbox")).containsExactly(
                "id uuid", "event_type text", "event_version integer", "aggregate_id text", "payload text",
                "trace_id text", "occurred_at timestamptz", "available_at timestamptz", "attempts integer",
                "published_at timestamptz null", "dead_at timestamptz null");
    }

    @Test
    void repairColumns() {
        assertThat(columns("repair")).containsExactly(
                "id uuid", "run_id uuid", "workflow_name text", "step_name text", "signature text null",
                "status text", "proposed_by text null", "reason text null", "patch text null",
                "evidence text null", "created_at timestamptz", "decided_at timestamptz null");
    }

    @Test
    void oneOpenProposalPerSignatureAndOneRetryPerRun() {
        assertThat(strings("""
                select indexdef from pg_indexes where schemaname = 'engine' and tablename = 'repair'
                """))
                .anyMatch(index -> index.contains("UNIQUE") && index.contains("(workflow_name, signature)")
                        && index.contains("PROPOSED"))
                .anyMatch(index -> index.contains("UNIQUE") && index.contains("(run_id)")
                        && index.contains("RETRIED"));
    }

    @Test
    void keysAndReferences() {
        assertThat(strings("""
                select conrelid::regclass || ' ' || pg_get_constraintdef(oid) from pg_constraint
                where connamespace = 'engine'::regnamespace and contype in ('p', 'u', 'f')
                  and conrelid <> to_regclass('engine.flyway_schema_history')
                """)).containsExactlyInAnyOrder(
                "engine.workflow_run PRIMARY KEY (id)",
                "engine.workflow_run UNIQUE (workflow_name, run_key)",
                "engine.step_run PRIMARY KEY (id)",
                "engine.step_run UNIQUE (run_id, step_name)",
                "engine.step_run FOREIGN KEY (run_id) REFERENCES engine.workflow_run(id)",
                "engine.step_attempt PRIMARY KEY (lease_token)",
                "engine.step_attempt FOREIGN KEY (step_run_id) REFERENCES engine.step_run(id)",
                "engine.outbox PRIMARY KEY (id)",
                "engine.event_delivery PRIMARY KEY (event_id, consumer)",
                "engine.event_delivery FOREIGN KEY (event_id) REFERENCES engine.outbox(id)",
                "engine.repair PRIMARY KEY (id)",
                "engine.repair FOREIGN KEY (run_id) REFERENCES engine.workflow_run(id)");
    }

    @Test
    void dueStepsAreIndexed() {
        assertThat(strings("""
                select indexdef from pg_indexes where schemaname = 'engine' and tablename = 'step_run'
                """)).anyMatch(index -> index.endsWith("(status, available_at)"));
    }

    @Test
    void aRunKeyIsUsedOncePerWorkflow() {
        insertRun("test.flow", "key");

        assertThatThrownBy(() -> insertRun("test.flow", "key")).isInstanceOf(DuplicateKeyException.class);
        assertThatCode(() -> insertRun("test.other", "key")).doesNotThrowAnyException();
    }

    @Test
    void aStepNameIsUsedOncePerRunAndNeedsARun() {
        UUID runId = insertRun("test.flow", "key");
        insertStep(runId, "fetch");

        assertThatThrownBy(() -> insertStep(runId, "fetch")).isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> insertStep(UUID.randomUUID(), "fetch"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void jsonIsKeptExactlyAsGiven() {
        insertRun("test.flow", "key");

        assertThat(strings("select input from engine.workflow_run")).containsExactly("{ \"b\":1,  \"a\":2 }");
    }

    private UUID insertRun(String workflow, String runKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into engine.workflow_run
                    (id, workflow_name, workflow_version, run_key, status, input, trace_id, created_at)
                values (?, ?, 1, ?, 'RUNNING', '{ "b":1,  "a":2 }', 'trace', timestamptz '2026-12-23T10:00:00Z')
                """).params(id, workflow, runKey).update();
        return id;
    }

    private void insertStep(UUID runId, String stepName) {
        jdbc.sql("""
                insert into engine.step_run
                    (id, run_id, step_name, seq, status, attempt, available_at, input, created_at)
                values (?, ?, ?, 1, 'READY', 0, timestamptz '2026-12-23T10:00:00Z', '{}',
                    timestamptz '2026-12-23T10:00:00Z')
                """).params(UUID.randomUUID(), runId, stepName).update();
    }

    private List<String> strings(String query) {
        return jdbc.sql(query).query(String.class).list();
    }

    /** "name type", with "null" added when the column may be empty. */
    private List<String> columns(String table) {
        return jdbc.sql("""
                select column_name || ' '
                    || case data_type when 'timestamp with time zone' then 'timestamptz' else data_type end
                    || case is_nullable when 'YES' then ' null' else '' end
                from information_schema.columns
                where table_schema = 'engine' and table_name = ?
                order by ordinal_position
                """).param(table).query(String.class).list();
    }
}
