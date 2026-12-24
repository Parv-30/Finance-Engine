package com.financeengine.filings.api;

/** The site entry does not permit fetching. The message is safe to show. */
public class SiteNotPermittedException extends RuntimeException {

    public SiteNotPermittedException(String reason) {
        super(reason);
    }
}
