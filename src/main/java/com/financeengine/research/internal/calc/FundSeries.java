package com.financeengine.research.internal.calc;

import com.financeengine.marketdata.api.NavPoint;
import java.util.List;

/** The stored prices of one fund, in any order. */
public record FundSeries(int schemeCode, List<NavPoint> points) {
}
