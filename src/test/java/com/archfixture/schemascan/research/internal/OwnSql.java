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
            """;
}
