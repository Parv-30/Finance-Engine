package com.financeengine.research.api;

/**
 * What a request would send.
 *
 * @param instructions the fixed instructions that go with the data
 * @param text the data about the company
 * @param contentHash of the instructions and the data, to be given back to confirm them
 */
public record ExplanationPreview(String instructions, String text, String contentHash) {
}
