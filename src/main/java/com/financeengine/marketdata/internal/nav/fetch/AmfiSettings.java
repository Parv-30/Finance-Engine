package com.financeengine.marketdata.internal.nav.fetch;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;

/**
 * @param historyUrl without a query, since the dates are added as one
 * @param cacheDir where downloaded files are kept
 * @param maxBytes the largest download accepted
 * @param deadline how long a whole download may take, from the request to the last byte
 */
public record AmfiSettings(URI latestUrl, URI historyUrl, Path cacheDir, long maxBytes, Duration deadline) {
}
