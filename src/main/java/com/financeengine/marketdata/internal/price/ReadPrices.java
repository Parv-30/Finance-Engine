package com.financeengine.marketdata.internal.price;

import java.util.List;

/** @param rows one for each ISIN and date, in file order */
record ReadPrices(List<PriceRow> rows, List<HeldPriceLine> held) {
}
