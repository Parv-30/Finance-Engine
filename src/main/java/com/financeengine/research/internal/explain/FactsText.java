package com.financeengine.research.internal.explain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;

/**
 * The data text about one company, with what the reply check needs to know of it.
 *
 * @param periodEnds the period ends written in the text
 */
record FactsText(String text, String companyName, List<LocalDate> periodEnds) {

    FactsText {
        periodEnds = List.copyOf(periodEnds);
    }

    /** Of the data alone: a stored explanation is out of date when this changes. */
    String hash() {
        return sha256(text);
    }

    /** Of all that is confirmed and sent: the instructions and the data. */
    String contentHash(String instructions) {
        // the character zero is in neither, so no text can move from one to the other
        return sha256(instructions + '\0' + text);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
