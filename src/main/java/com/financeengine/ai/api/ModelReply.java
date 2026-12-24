package com.financeengine.ai.api;

/** The text is as untrusted as what was sent: the caller checks it before use. */
public record ModelReply(String text, String model, boolean fromCache) {
}
