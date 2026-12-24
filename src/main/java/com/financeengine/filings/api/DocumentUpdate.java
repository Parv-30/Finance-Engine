package com.financeengine.filings.api;

import java.time.LocalDate;

/**
 * @param publishedOn null if the source does not show it
 * @param url a new direct address for a document not yet stored; null leaves it
 */
public record DocumentUpdate(DocumentKind kind, LocalDate publishedOn, String url) {
}
