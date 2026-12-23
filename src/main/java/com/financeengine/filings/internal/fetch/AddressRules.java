package com.financeengine.filings.internal.fetch;

import static com.financeengine.filings.internal.fetch.FetchException.Kind.NOT_PERMITTED;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Which addresses may be asked at all. */
final class AddressRules {

    // Refused here, whatever a site entry says (RFC 0005).
    private static final List<String> EXCHANGES = List.of("nseindia.com", "bseindia.com");

    private AddressRules() {
    }

    static void check(URI url, Set<String> allowedHosts) throws FetchException {
        require("https".equalsIgnoreCase(url.getScheme()), "only HTTPS is fetched", url);
        require(url.getHost() != null && url.getPort() <= 0xffff, "no usable host", url);
        require(url.getRawUserInfo() == null, "an address with a user name is not fetched", url);
        String host = host(url.getHost());
        require(EXCHANGES.stream().noneMatch(exchange -> host.equals(exchange) || host.endsWith("." + exchange)),
                "exchange hosts are never fetched", url);
        require(allowedHosts.contains(host), "not a host of this site entry", url);
        require(!hasDotSegment(url.getRawPath()), "a path that climbs is not fetched", url);
    }

    static String host(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        while (lower.endsWith(".")) {
            lower = lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    /** False for this computer, the local network and anything else that is not an ordinary public address. */
    static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if (!(address instanceof Inet4Address)) {
            // Global unicast only, and not 6to4, which carries an IPv4 address inside.
            return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02);
        }
        boolean shared = first == 100 && second >= 64 && second <= 127;
        boolean linkLocal = first == 169 && second == 254;
        boolean privateRange = first == 10 || first == 172 && second >= 16 && second <= 31
                || first == 192 && second == 168;
        boolean special = first == 192 && second == 0 && bytes[2] == 0 || first == 198 && (second & 0xfe) == 18;
        // 224 and above is multicast and reserved.
        return first != 0 && first != 127 && first < 224 && !shared && !linkLocal && !privateRange && !special;
    }

    private static boolean hasDotSegment(String path) {
        for (String segment : path.split("/")) {
            String dots = segment.replace("%2e", ".").replace("%2E", ".");
            if (dots.equals(".") || dots.equals("..")) {
                return true;
            }
        }
        return false;
    }

    private static void require(boolean met, String why, URI url) throws FetchException {
        if (!met) {
            throw new FetchException(NOT_PERMITTED, "Not requested, " + why + ": " + url);
        }
    }
}
