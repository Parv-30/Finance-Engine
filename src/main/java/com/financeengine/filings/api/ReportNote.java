package com.financeengine.filings.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Written by a language model: the topic and summary are its words, to be shown as plain text.
 *
 * @param quote as it stands on the page, with line breaks as spaces
 * @param dropped how many notes of the same reply failed the checks and were not kept
 */
public record ReportNote(UUID id, UUID documentId, String topic, String quote, int page, String summary,
        String model, String promptVersion, Instant createdAt, int dropped) {
}
