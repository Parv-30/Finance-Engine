package com.financeengine.research.api;

import java.math.BigDecimal;
import java.util.List;

/** What the owner should know about the newest saved shortlist, worked out when asked for. */
public interface ShortlistAlerts {

    /**
     * Shortlisted companies whose latest adjusted close is at least {@code percent} below its
     * highest of {@code days} days.
     */
    List<ShareFall> falls(BigDecimal percent, int days);
}
