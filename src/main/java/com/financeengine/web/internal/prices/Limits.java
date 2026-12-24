package com.financeengine.web.internal.prices;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class Limits {

    static int check(int limit, int largest) {
        if (limit < 1 || limit > largest) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be from 1 to " + largest);
        }
        return limit;
    }

    private Limits() {
    }
}
