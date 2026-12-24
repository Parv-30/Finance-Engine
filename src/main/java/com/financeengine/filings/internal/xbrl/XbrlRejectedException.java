package com.financeengine.filings.internal.xbrl;

/** The whole file is refused. The message never carries the file's own text. */
public class XbrlRejectedException extends RuntimeException {

    XbrlRejectedException(String problem) {
        super(problem);
    }
}
