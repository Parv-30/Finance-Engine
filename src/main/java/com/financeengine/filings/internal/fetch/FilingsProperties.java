package com.financeengine.filings.internal.fetch;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * A bad value stops startup.
 *
 * @param scrapeEnabled false stops every request to a company's website
 * @param requestGap the shortest time between two requests
 * @param maxRequestsPerRun robots.txt and redirects included
 * @param maxBytes the largest body accepted
 * @param userAgentContact added to our name when a site's terms ask for one
 * @param agentVersion filled in by the build
 */
@ConfigurationProperties("finance.filings")
record FilingsProperties(
        @DefaultValue("false") boolean scrapeEnabled,
        @DefaultValue("10s") Duration requestGap,
        @DefaultValue("6") int maxRequestsPerRun,
        @DefaultValue("80MB") DataSize maxBytes,
        @DefaultValue("") String userAgentContact,
        @DefaultValue("data/filings") Path dataDir,
        @DefaultValue("dev") String agentVersion) {

    private static final Duration SHORTEST_GAP = Duration.ofSeconds(5);
    private static final int MOST_REQUESTS = 6;
    private static final DataSize LARGEST_BODY = DataSize.ofMegabytes(80);

    FilingsProperties {
        require(requestGap != null && requestGap.compareTo(SHORTEST_GAP) >= 0, "request-gap must be at least 5s");
        require(maxRequestsPerRun >= 1 && maxRequestsPerRun <= MOST_REQUESTS,
                "max-requests-per-run must be from 1 to 6");
        require(maxBytes != null && maxBytes.toBytes() >= 1 && maxBytes.compareTo(LARGEST_BODY) <= 0,
                "max-bytes must be from 1B to 80MB");
        userAgentContact = userAgentContact == null ? "" : userAgentContact.strip();
        // Printable ASCII, without what would let it end the comment and pose as something else.
        require(userAgentContact.matches("[\\x20-\\x7e&&[^();]]{0,200}"),
                "user-agent-contact must be at most 200 plain characters without brackets or semicolons");
        require(dataDir != null && !dataDir.toString().isBlank(), "data-dir is required");
        require(agentVersion != null && agentVersion.matches("[A-Za-z0-9._-]+"),
                "agent-version must be a version number");
    }

    String userAgent() {
        String contact = userAgentContact.isEmpty() ? "" : "; " + userAgentContact;
        return "finance-engine/" + agentVersion + " (automated; personal research" + contact + ")";
    }

    private static void require(boolean met, String message) {
        if (!met) {
            throw new IllegalArgumentException("finance.filings." + message);
        }
    }
}
