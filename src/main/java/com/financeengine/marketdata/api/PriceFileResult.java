package com.financeengine.marketdata.api;

/**
 * @param stored prices that are new
 * @param unchanged lines that change nothing: the value is already stored, or the owner has turned it
 *        down, in which case it is kept as a rejected held row that can still be accepted
 * @param held lines of the file that are held for review
 * @param rejected why nothing was read from the file, or null
 */
public record PriceFileResult(String fileName, int stored, int unchanged, int held, String rejected) {
}
