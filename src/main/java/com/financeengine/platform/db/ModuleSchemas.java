package com.financeengine.platform.db;

import java.util.List;

/** The database schemas, one for each module that owns data. */
public final class ModuleSchemas {

    public static final List<String> NAMES =
            List.of("engine", "marketdata", "filings", "research", "portfolio", "ai", "interests");

    private ModuleSchemas() {
    }
}
