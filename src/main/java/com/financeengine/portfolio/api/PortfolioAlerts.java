package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.util.List;

/** What the owner should know about the holdings, worked out when asked for. */
public interface PortfolioAlerts {

    /** Held funds whose latest NAV is at least {@code percent} below its highest of {@code days} days. */
    List<FundFall> falls(BigDecimal percent, int days);

    /** SIP purchases still pending more than {@code days} days after their date. */
    List<StuckPurchase> stuck(int days);
}
