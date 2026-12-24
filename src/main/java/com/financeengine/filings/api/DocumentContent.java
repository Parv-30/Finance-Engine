package com.financeengine.filings.api;

import java.nio.file.Path;

/**
 * A stored file, which is untrusted: it is to be served as an attachment.
 *
 * @param name its original name
 */
public record DocumentContent(Path file, String name) {
}
