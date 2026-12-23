package com.financeengine.filings.internal.fetch;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The rules of one robots.txt that apply to us. The group for everyone and a group naming us are
 * both obeyed: an address has to be allowed by each, so our own group can only narrow. Within
 * each, repeated groups are merged, the longest matching rule wins and a tie allows.
 */
final class RobotsRules {

    static final RobotsRules NONE = new RobotsRules(List.of(), List.of(), Duration.ZERO);

    private static final Duration ENDLESS = Duration.ofDays(1);

    private record Rule(String pattern, boolean allow) {
    }

    private final List<Rule> everyone;
    private final List<Rule> ours;
    private final Duration crawlDelay;

    private RobotsRules(List<Rule> everyone, List<Rule> ours, Duration crawlDelay) {
        this.everyone = everyone;
        this.ours = ours;
        this.crawlDelay = crawlDelay;
    }

    static RobotsRules parse(String text, String agent) {
        List<Rule> everyone = new ArrayList<>();
        List<Rule> ours = new ArrayList<>();
        Duration delay = Duration.ZERO;
        boolean forEveryone = false;
        boolean forUs = false;
        boolean namingAgents = false;
        for (String line : text.replace("\uFEFF", "").split("\r\n|\r|\n")) {
            String content = line.split("#", 2)[0];
            int colon = content.indexOf(':');
            // Blank and unknown lines do not end a group.
            if (colon < 0) {
                continue;
            }
            String field = content.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = content.substring(colon + 1).strip();
            if (field.equals("user-agent")) {
                if (!namingAgents) {
                    forEveryone = false;
                    forUs = false;
                    namingAgents = true;
                }
                forEveryone |= value.equals("*");
                forUs |= value.split("/", 2)[0].strip().equalsIgnoreCase(agent);
            } else if (field.equals("allow") || field.equals("disallow")) {
                namingAgents = false;
                if (!value.isEmpty()) {
                    Rule rule = new Rule(canonical(value), field.equals("allow"));
                    if (forEveryone) {
                        everyone.add(rule);
                    }
                    if (forUs) {
                        ours.add(rule);
                    }
                }
            } else if (field.equals("crawl-delay")) {
                namingAgents = false;
                Duration asked = seconds(value);
                if ((forEveryone || forUs) && asked.compareTo(delay) > 0) {
                    delay = asked;
                }
            }
        }
        return new RobotsRules(everyone, ours, delay);
    }

    /** Zero if none was asked for. */
    Duration crawlDelay() {
        return crawlDelay;
    }

    /** @param path the path of an address, with its query */
    boolean allows(String path) {
        String asked = canonical(path);
        return allows(everyone, asked) && allows(ours, asked);
    }

    private static boolean allows(List<Rule> rules, String path) {
        int longest = -1;
        boolean allowed = true;
        for (Rule rule : rules) {
            int length = rule.pattern().length();
            if (length >= longest && matches(rule.pattern(), path)) {
                allowed = rule.allow() || length == longest && allowed;
                longest = length;
            }
        }
        return allowed;
    }

    /** A match from the start of the path; * is any run of characters, a closing $ the end. */
    private static boolean matches(String pattern, String path) {
        boolean toTheEnd = pattern.endsWith("$");
        String[] pieces = (toTheEnd ? pattern.substring(0, pattern.length() - 1) : pattern).split("\\*", -1);
        if (!path.startsWith(pieces[0])) {
            return false;
        }
        int at = pieces[0].length();
        if (pieces.length == 1) {
            return !toTheEnd || at == path.length();
        }
        for (int i = 1; i < pieces.length - 1; i++) {
            int found = path.indexOf(pieces[i], at);
            if (found < 0) {
                return false;
            }
            at = found + pieces[i].length();
        }
        String last = pieces[pieces.length - 1];
        return toTheEnd ? path.length() - last.length() >= at && path.endsWith(last) : path.indexOf(last, at) >= 0;
    }

    /** One spelling for each path, so that escaping a character does not slip past a rule. */
    private static String canonical(String path) {
        byte[] bytes = path.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            boolean escaped = value == '%' && i + 2 < bytes.length && hex(bytes[i + 1]) >= 0 && hex(bytes[i + 2]) >= 0;
            if (escaped) {
                value = hex(bytes[i + 1]) * 16 + hex(bytes[i + 2]);
                i += 2;
            }
            boolean plain = escaped ? isUnreserved(value) : value > ' ' && value < 0x7f;
            if (plain) {
                out.append((char) value);
            } else {
                out.append('%').append(String.format("%02X", value));
            }
        }
        return out.toString();
    }

    private static int hex(byte digit) {
        return Character.digit((char) digit, 16);
    }

    private static boolean isUnreserved(int value) {
        return value < 0x80 && (Character.isLetterOrDigit(value) || "-._~".indexOf(value) >= 0);
    }

    // A value that is not a number is ignored.
    private static Duration seconds(String value) {
        if (!value.matches("[0-9]+(\\.[0-9]*)?")) {
            return Duration.ZERO;
        }
        BigDecimal millis = new BigDecimal(value).movePointRight(3);
        return millis.compareTo(BigDecimal.valueOf(ENDLESS.toMillis())) > 0 ? ENDLESS
                : Duration.ofMillis(millis.longValue());
    }
}
