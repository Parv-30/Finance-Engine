package com.financeengine.filings.internal.xbrl;

/** Where in the file a figure comes from. Several tags or contexts are joined by " + ". */
public record XbrlSource(String tag, String context) {
}
