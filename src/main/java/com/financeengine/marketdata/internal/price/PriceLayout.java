package com.financeengine.marketdata.internal.price;

/** How one kind of price file is written. Another kind is added by implementing this. */
interface PriceLayout {

    boolean matches(String header);

    /** @throws IllegalArgumentException with the reason the line is to be held */
    PriceRow read(String line, int lineNumber);
}
