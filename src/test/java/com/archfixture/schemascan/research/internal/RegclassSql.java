package com.archfixture.schemascan.research.internal;

public class RegclassSql {

    static final String SQL = """
            select 'engine.workflow_run'::regclass;
            select '"ai"."prompt"' :: REGCLASS;
            """;
}
