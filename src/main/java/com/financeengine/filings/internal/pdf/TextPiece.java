package com.financeengine.filings.internal.pdf;

/**
 * One word. In points, from the left and the top of the page as its text reads.
 *
 * @param baseline words of one printed row share it
 */
public record TextPiece(String text, float left, float right, float baseline, float height) {
}
