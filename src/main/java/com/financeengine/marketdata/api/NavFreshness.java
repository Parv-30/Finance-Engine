package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.Optional;

/** Whether the stored NAVs are old. */
public interface NavFreshness {

    /** The newest NAV date, only if it is more than {@code days} days old. */
    Optional<LocalDate> newerThan(int days);
}
