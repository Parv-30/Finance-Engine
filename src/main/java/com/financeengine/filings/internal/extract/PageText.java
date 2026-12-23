package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.pdf.TextPiece;
import java.util.List;

/**
 * One page chosen as part of a statement.
 *
 * @param words with positions, for the first reading
 * @param fileLines in the file's own order, for the second reading
 */
public record PageText(int number, StatementPart part, List<TextPiece> words, List<String> fileLines) {
}
