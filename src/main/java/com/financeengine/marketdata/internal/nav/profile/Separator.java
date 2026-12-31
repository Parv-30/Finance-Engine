package com.financeengine.marketdata.internal.nav.profile;

import java.util.Arrays;

/** What a profile may say divides the fields of a line. */
public enum Separator {

    SEMICOLON(';'),
    COMMA(','),
    PIPE('|'),
    TAB('\t');

    private final char mark;

    Separator(char mark) {
        this.mark = mark;
    }

    public char mark() {
        return mark;
    }

    /** Every field, the empty ones at the end included. */
    public String[] split(String line) {
        return line.split("\\Q" + mark + "\\E", -1);
    }

    static Separator of(char mark) {
        return Arrays.stream(values()).filter(separator -> separator.mark == mark).findFirst()
                .orElseThrow(() -> new IllegalStateException("Not a separator: " + mark));
    }
}
