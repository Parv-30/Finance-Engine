package com.financeengine.filings.api;

import java.util.UUID;

public class DocumentNotFoundException extends RuntimeException {

    public DocumentNotFoundException(UUID id) {
        super("There is no document " + id);
    }
}
