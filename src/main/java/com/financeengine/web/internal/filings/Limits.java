package com.financeengine.web.internal.filings;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class Limits {

    private static final int LARGEST = 500;

    static int check(int limit) {
        if (limit < 1 || limit > LARGEST) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be from 1 to " + LARGEST);
        }
        return limit;
    }

    private Limits() {
    }
}
