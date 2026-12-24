package com.financeengine.filings.internal.acceptance;

import java.util.List;

/**
 * @param unmet the conditions not met
 * @param evidence what was found to confirm the statement, one a line
 */
record Assessment(List<String> unmet, List<String> evidence) {
}
