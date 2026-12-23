package com.archfixture.schemascan.research.internal;

public class ForeignSql {

    static final String SQL = """
            SELECT * FROM marketdata.nav n
            Join filings.figure f ON true;
            insert INTO portfolio.holding VALUES (1);
            UPDATE
                engine.workflow_run SET status = 'x';
            create table if not exists ai.prompt (id uuid);
            drop table if exists marketdata.nav;
            ALTER TABLE IF EXISTS filings.figure ADD COLUMN note text;
            truncate portfolio.holding;
            select * from "engine".step_run;
            select * from \"ai\".prompt;
            create unique index nav_date on marketdata.nav (date);
            update only filings.figure set page = 1;
            delete from research.score s using portfolio.holding h where s.id = h.id;
            """;
}
