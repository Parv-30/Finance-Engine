package com.financeengine.filings.internal.statement;

import java.util.Set;

/**
 * What tells one statement page from another, whatever file it is in.
 *
 * @param lines the label and figures of each line that ends in two figures
 * @param figures each printed amount with where it stands
 */
public record PageMarks(int page, Set<String> lines, Set<String> figures) {
}
