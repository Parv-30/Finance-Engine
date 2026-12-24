package com.financeengine.filings.api;

import java.util.UUID;

public class StatementNotFoundException extends RuntimeException {

    public StatementNotFoundException(UUID id) {
        super("No statement " + id);
    }
}
