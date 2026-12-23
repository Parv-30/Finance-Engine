package com.financeengine.engine.api;

import java.util.Optional;

/** @param limit from 1 to 200 */
public record RunQuery(Optional<String> workflow, Optional<RunStatus> status, int limit) {

    private static final int MAX_LIMIT = 200;

    public RunQuery {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be from 1 to " + MAX_LIMIT + ": " + limit);
        }
    }
}
