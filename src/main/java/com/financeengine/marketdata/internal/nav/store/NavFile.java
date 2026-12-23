package com.financeengine.marketdata.internal.nav.store;

import java.time.Instant;

/** A downloaded file as kept on disk. Its source is the layout it was parsed with. */
public record NavFile(String sha256, String url, String path, long sizeBytes, Instant fetchedAt) {
}
