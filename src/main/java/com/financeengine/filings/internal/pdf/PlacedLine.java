package com.financeengine.filings.internal.pdf;

/**
 * A printed line with where it stands, in points.
 *
 * @param bold every letter of it is bold
 * @param startsBold its first letter is bold
 * @param firstWordRight where its first word ends
 */
record PlacedLine(String text, boolean bold, boolean startsBold, float left, float right, float firstWordRight) {
}
