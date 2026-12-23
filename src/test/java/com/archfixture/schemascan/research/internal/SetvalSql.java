package com.archfixture.schemascan.research.internal;

public class SetvalSql {

    static final String SQL = """
            select setval('portfolio.holding_id_seq', 100);
            """;
}
