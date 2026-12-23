package com.financeengine.marketdata.internal.nav.fetch;

import java.io.IOException;
import java.net.URI;

/** The publisher answered, but not with the file. */
public class HttpStatusException extends IOException {

    private final int status;

    HttpStatusException(URI url, int status) {
        super("Download of " + url + " answered status " + status);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
