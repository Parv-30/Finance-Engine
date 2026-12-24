package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * @param pages in order, each once
 * @param siteVerdict what the company's site terms allow, or null if not recorded; it does not block
 * @param termsNote the owner's note on those terms, or null
 */
public record NotesPreview(UUID documentId, List<Integer> pages, String text, String contentHash,
        SiteVerdict siteVerdict, String termsNote) {
}
