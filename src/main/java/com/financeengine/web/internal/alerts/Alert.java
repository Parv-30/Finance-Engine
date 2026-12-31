package com.financeengine.web.internal.alerts;

import java.time.LocalDate;

/**
 * @param href the page where the owner can look or act
 * @param asOf the date of what the alert is about; null if it has none
 */
record Alert(String kind, Severity severity, String title, String whatToDo, String href, LocalDate asOf) {

    enum Severity {
        /** The owner has something to do. */
        ACT,
        /** Worth knowing. */
        KNOW
    }
}
