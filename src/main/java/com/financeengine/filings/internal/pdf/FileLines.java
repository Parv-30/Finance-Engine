package com.financeengine.filings.internal.pdf;

import java.util.List;

/** The lines of a page in the order the file draws them, and which of them are headings. */
public record FileLines(List<String> lines, List<Heading> headings) {
}
