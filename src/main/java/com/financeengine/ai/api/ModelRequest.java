package com.financeengine.ai.api;

import java.util.Objects;

/**
 * @param purpose what the reply is for, such as {@code risk-notes}; recorded with the call
 * @param untrustedText sent as data, apart from the instructions; neither is stored or logged
 */
public record ModelRequest(String purpose, String promptVersion, String instructions,
        String untrustedText, int maxOutputTokens) {

    public ModelRequest {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(promptVersion, "promptVersion");
        Objects.requireNonNull(instructions, "instructions");
        Objects.requireNonNull(untrustedText, "untrustedText");
        if (maxOutputTokens < 1) {
            throw new IllegalArgumentException("maxOutputTokens must be positive");
        }
    }

    /** Without the texts, so that a request can never put them in a log. */
    @Override
    public String toString() {
        return "ModelRequest[purpose=" + purpose + ", promptVersion=" + promptVersion + "]";
    }
}
