package com.financeengine.ai.internal;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The settings under {@code finance.ai}. */
@ConfigurationProperties("finance.ai")
record AiProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String model,
        @DefaultValue("") String apiKey,
        @DefaultValue("https://integrate.api.nvidia.com/v1") URI baseUrl,
        @DefaultValue("10") int requestsPerMinute,
        @DefaultValue("100") int maxCallsPerDay,
        @DefaultValue("60000") int maxInputChars,
        @DefaultValue("4000") int maxOutputTokens,
        @DefaultValue("120s") Duration timeout) {

    private static final String SERVICE_HOST = "integrate.api.nvidia.com";
    // Addresses and not names, which could be made to lead elsewhere.
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "[::1]");
    // Anything else cannot go in a header, and the refusal of it would quote the key.
    private static final Pattern HEADER_SAFE = Pattern.compile("[\\x21-\\x7e]+");

    AiProperties {
        model = model == null ? "" : model.strip();
        apiKey = apiKey == null ? "" : apiKey.strip();
        requireAllowed(baseUrl);
        if (requestsPerMinute < 1 || maxCallsPerDay < 1 || maxInputChars < 1 || maxOutputTokens < 1
                || !timeout.isPositive()) {
            throw new IllegalArgumentException("The limits under finance.ai must be positive");
        }
    }

    boolean configured() {
        return enabled && !model.isEmpty() && HEADER_SAFE.matcher(apiKey).matches();
    }

    boolean sendsToThisComputer() {
        return LOOPBACK.contains(baseUrl.getHost());
    }

    /** The key goes to the service over HTTPS, or to this computer in tests, and nowhere else. */
    private static void requireAllowed(URI url) {
        String scheme = url.getScheme();
        String host = url.getHost();
        boolean plain = host != null && url.getRawUserInfo() == null && url.getRawQuery() == null
                && url.getRawFragment() == null;
        boolean service = "https".equals(scheme) && SERVICE_HOST.equals(host)
                && (url.getPort() == -1 || url.getPort() == 443);
        boolean local = ("http".equals(scheme) || "https".equals(scheme)) && host != null
                && LOOPBACK.contains(host);
        if (!plain || !(service || local)) {
            throw new IllegalArgumentException(
                    "finance.ai.base-url must be https://" + SERVICE_HOST + " or this computer");
        }
    }

    @Override
    public String toString() {
        return "AiProperties[enabled=" + enabled + ", model=" + model + ", baseUrl=" + baseUrl + "]";
    }
}
