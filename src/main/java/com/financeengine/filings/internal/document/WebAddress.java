package com.financeengine.filings.internal.document;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

/** Addresses as the owner types them and as pages write them. */
public final class WebAddress {

    private static final int LONGEST = 2000;
    private static final int LONGEST_NAME = 200;
    private static final String PLAIN = "-._~:/?#@!$&'()*+,;=";

    private WebAddress() {
    }

    /** Spaces and the like encoded and the fragment dropped; empty if it is no address at all. */
    public static Optional<URI> parse(String text) {
        if (text == null || text.length() > LONGEST) {
            return Optional.empty();
        }
        String address = text.strip();
        int fragment = address.indexOf('#');
        if (fragment >= 0) {
            address = address.substring(0, fragment);
        }
        try {
            URI url = new URI(encoded(address));
            return url.toString().length() > LONGEST ? Optional.empty() : Optional.of(url);
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /** An HTTPS address with a host and no user name. */
    public static Optional<URI> https(String text) {
        return parse(text).filter(url -> "https".equalsIgnoreCase(url.getScheme())
                && url.getHost() != null && url.getRawUserInfo() == null);
    }

    public static String host(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        while (lower.endsWith(".")) {
            lower = lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    /** The last part of the path, for showing and never for naming a file. */
    public static String fileName(URI url) {
        String path = url.getPath() == null ? "" : url.getPath();
        return displayName(path.substring(path.lastIndexOf('/') + 1));
    }

    static String displayName(String name) {
        String clean = name.replaceAll("[\\p{Cc}\\p{Cf}/\\\\]", "").strip();
        if (clean.isEmpty()) {
            return "document";
        }
        // The end is kept, as it holds the extension.
        return clean.length() <= LONGEST_NAME ? clean : clean.substring(clean.length() - LONGEST_NAME);
    }

    private static String encoded(String address) {
        byte[] bytes = address.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            char next = (char) (bytes[i] & 0xff);
            boolean plain = next < 128 && (Character.isLetterOrDigit(next) || PLAIN.indexOf(next) >= 0);
            if (plain || next == '%' && isHex(bytes, i + 1) && isHex(bytes, i + 2)) {
                out.append(next);
            } else {
                out.append(String.format("%%%02X", (int) next));
            }
        }
        return out.toString();
    }

    private static boolean isHex(byte[] bytes, int at) {
        return at < bytes.length && Character.digit((char) bytes[at], 16) >= 0;
    }
}
