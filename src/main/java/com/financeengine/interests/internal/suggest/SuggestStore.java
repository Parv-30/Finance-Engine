package com.financeengine.interests.internal.suggest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** What has been learned, as stored. Read only. */
interface SuggestStore {

    /** By topic. */
    Map<String, BigDecimal> strengths();

    /** Oldest first. */
    List<ActivityRow> activities();
}
