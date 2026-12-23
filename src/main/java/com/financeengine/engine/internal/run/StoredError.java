package com.financeengine.engine.internal.run;

/** Makes an error message fit for the database. */
final class StoredError {

    private static final int MAX_LENGTH = 2000;

    private StoredError() {
    }

    /** Without NUL, which PostgreSQL text rejects, and cut to length. Null stays null. */
    static String of(String message) {
        if (message == null) {
            return null;
        }
        String text = message.replace("\0", "");
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        boolean splitsPair = Character.isHighSurrogate(text.charAt(MAX_LENGTH - 1));
        return text.substring(0, splitsPair ? MAX_LENGTH - 1 : MAX_LENGTH);
    }
}
