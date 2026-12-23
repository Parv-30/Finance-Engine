package com.financeengine.filings.internal.pdf;

/** The file is not read. Carries no cause or message that could repeat its path or content. */
public class PdfRefusedException extends RuntimeException {

    public enum Reason {
        TOO_LARGE, TOO_MANY_PAGES, ENCRYPTED, UNREADABLE, TOO_COMPLEX, TIMED_OUT
    }

    private final Reason reason;

    PdfRefusedException(Reason reason) {
        super("PDF refused: " + reason);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
