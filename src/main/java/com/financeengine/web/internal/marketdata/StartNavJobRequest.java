package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobScope;

/** @param scope for a backfill; HELD if left out */
record StartNavJobRequest(NavJobKind kind, NavJobScope scope) {
}
