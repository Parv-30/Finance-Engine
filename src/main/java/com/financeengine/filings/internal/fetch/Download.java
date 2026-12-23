package com.financeengine.filings.internal.fetch;

import java.net.URI;
import java.nio.file.Path;

/**
 * A body saved to disk. The caller moves or deletes the file.
 *
 * @param url where it came from, after any redirect
 * @param contentType as the site said it, or null
 */
public record Download(URI url, Path file, String sha256, long bytes, String contentType) {
}
