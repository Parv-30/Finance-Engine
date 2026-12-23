/**
 * Reading figures from the words of statement pages, without any AI. Pure code: nothing is stored
 * or logged. Labels and layout distances are resource files under {@code filings/extract}.
 *
 * <p>Two readings are built differently, one from word positions and one from the file's own text
 * order, and share only the number, date, unit and label rules. A dash or blank is unknown.
 */
package com.financeengine.filings.internal.extract;
