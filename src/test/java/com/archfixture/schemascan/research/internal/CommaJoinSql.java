package com.archfixture.schemascan.research.internal;

public class CommaJoinSql {

    static final String SQL = """
            select * from research.score s, marketdata.nav n where s.id = n.id;
            select * from totals,filings.figure;
            select * from research.score as s,
                          research.shortlist l,
                          "portfolio".holding h;
            delete from research.score using research.shortlist l, engine.step_run r;
            """;
}
