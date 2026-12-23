package com.financeengine.filings.api;

import java.util.UUID;

public class CompanyNotFoundException extends RuntimeException {

    public CompanyNotFoundException(UUID id) {
        super("There is no company " + id);
    }
}
