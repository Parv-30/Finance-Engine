package com.financeengine.filings.internal.fetch;

import java.io.IOException;

/** Why nothing was fetched. */
public class FetchException extends IOException {

    public enum Kind {
        /** Our own rules forbid the request, or the rest of the run. */
        NOT_PERMITTED,
        /** robots.txt forbids this address. Others may still be allowed. */
        DISALLOWED,
        /** The site turned us away: the entry is to be set BLOCKED and the run failed. */
        REFUSED,
        /** The run has used its requests; the rest wait for the next one. */
        LIMIT_REACHED,
        /** No answer that could be used. */
        FAILED
    }

    private final Kind kind;

    FetchException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    FetchException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
