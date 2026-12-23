package com.financeengine.marketdata.internal.price;

import java.util.regex.Pattern;

final class Isins {

    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    private Isins() {
    }

    static boolean isWellFormed(String text) {
        return text != null && ISIN.matcher(text).matches();
    }
}
