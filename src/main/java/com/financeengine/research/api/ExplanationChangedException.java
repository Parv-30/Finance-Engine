package com.financeengine.research.api;

/** The figures changed after the preview: the owner has to see the new text first. */
public class ExplanationChangedException extends RuntimeException {

    public ExplanationChangedException() {
        super("The figures have changed since the preview");
    }
}
