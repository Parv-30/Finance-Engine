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

    String hash() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
