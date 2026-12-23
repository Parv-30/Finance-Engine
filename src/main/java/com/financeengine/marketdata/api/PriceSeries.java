package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.List;

/**
 * @param points oldest first
 * @param breakDates ex dates after the start of the window whose effect on prices is unknown
 * @param suspectDates dates in the window that may miss a corporate action: the close moved by more
 *        than the limit with no action recorded, or two ISINs gave different closes, in which case the
 *        date has no point
 */
public record PriceSeries(List<PricePoint> points, List<LocalDate> breakDates, List<LocalDate> suspectDates) {
}
