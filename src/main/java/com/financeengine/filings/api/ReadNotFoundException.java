package com.financeengine.filings.api;

import java.util.UUID;

public class ReadNotFoundException extends RuntimeException {

    public ReadNotFoundException(UUID id) {
        super("No read " + id);
    }
}
