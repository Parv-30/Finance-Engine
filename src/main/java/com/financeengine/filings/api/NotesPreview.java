package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * What the owner confirms: the instructions and the text, both sent as shown.
 *
 * @param pages in order, each once
 * @param instructions the fixed ones sent with the text
 * @param contentHash of the document, the instructions and the text
 * @param siteVerdict what the company's site terms allow, or null if not recorded; it does not block
 * @param termsNote the owner's note on those terms, or null
 */
public record NotesPreview(UUID documentId, List<Integer> pages, String instructions,
        String text, String contentHash,
        SiteVerdict siteVerdict, String termsNote) {
}
