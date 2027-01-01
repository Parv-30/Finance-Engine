package com.financeengine.marketdata.internal.nav.store;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * What is stored about a fund on either side of one of a file's dates. Every part may be null.
 *
 * @param earlier the nearest stored price before the date
 * @param later the nearest stored price after it
 * @param lastJump the latest earlier date with a price held as a jump
 * @param nextJump the earliest later one
 */
record StoredAround(Price earlier, Price later, LocalDate lastJump, LocalDate nextJump) {

    record Price(LocalDate date, BigDecimal nav) {
    }
}
