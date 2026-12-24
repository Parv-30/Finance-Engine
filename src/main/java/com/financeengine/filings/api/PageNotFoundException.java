package com.financeengine.filings.api;

public class PageNotFoundException extends RuntimeException {

    public PageNotFoundException(int page) {
        super("The file has no page " + page);
    }
}
