package com.financeengine.marketdata.api;

import java.util.UUID;

public class NavJobNotFoundException extends RuntimeException {

    public NavJobNotFoundException(UUID id) {
        super("There is no job " + id);
    }
}
