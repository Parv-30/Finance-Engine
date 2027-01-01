package com.financeengine.ai.api;

import java.util.Objects;

/**
 * @param purpose what the reply is for, such as {@code risk-notes}; recorded with the call
 * @param untrustedText sent as data, apart from the instructions; neither is stored or logged
 * @param keepReply false for a text that the reply might quote and that must not be stored: the
 *        call is recorded without the reply, which is then never given again
 */
public record ModelRequest(String purpose, String promptVersion, String instructions,
        String untrustedText, int maxOutputTokens, boolean keepReply) {

    public ModelRequest {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(promptVersion, "promptVersion");
        Objects.requireNonNull(instructions, "instructions");
        Objects.requireNonNull(untrustedText, "untrustedText");
        if (maxOutputTokens < 1) {
            throw new IllegalArgumentException("maxOutputTokens must be positive");
        }
    }

    /** A request whose reply is kept. */
    public ModelRequest(String purpose, String promptVersion, String instructions,
            String untrustedText, int maxOutputTokens) {
        this(purpose, promptVersion, instructions, untrustedText, maxOutputTokens, true);
    }

    public ModelRequest withoutKeepingReply() {
        return new ModelRequest(purpose, promptVersion, instructions, untrustedText, maxOutputTokens, false);
    }

    /** Without the texts, so that a request can never put them in a log. */
    @Override
    public String toString() {
        return "ModelRequest[purpose=" + purpose + ", promptVersion=" + promptVersion + "]";
    }
}
