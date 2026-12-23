package com.archfixture.schemascan.research.internal;

public class OwnSql {

    static final String SQL = """
            select * from research.score join research.shortlist on true;
            update research.score set value = 1;
            select marketdata_code from research.engine_notes;
            create table if not exists research.score (id uuid);
            truncate "research".score;
            create index score_id on research.score (id);
            update only research.score set value = 1;
            delete from research.score using research.shortlist;
            -- research depends on engine.api and is built using marketdata.api
            -- it reports on filings.api
            select * from research.score s, research.shortlist l;
            select * from research.score, "research".shortlist;
            select nextval('research.score_id_seq');
            select currval('"research".score_id_seq');
            select setval('research.score_id_seq', 1);
            select 'research.score'::regclass;
            -- scores are built from prices, filings.api and marketdata.api
            -- the inputs come from prices, filings, ai.
            -- nextval is never used on marketdata.nav
            """;

    // Figures are read from the cache, filings.api describes them.
    // A ::regclass cast or setval call must not name the marketdata.nav table.
}
