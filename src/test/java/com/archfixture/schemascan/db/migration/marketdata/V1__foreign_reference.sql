create table marketdata.nav (
    run_id uuid references engine.workflow_run (id)
);
alter table ai.prompt add column note text;
