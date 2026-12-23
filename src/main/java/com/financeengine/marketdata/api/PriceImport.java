package com.financeengine.marketdata.api;

import java.util.List;

/** @param files in file name order */
public record PriceImport(List<PriceFileResult> files) {
}
