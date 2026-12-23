package com.financeengine.engine.api;

import java.time.ZoneId;

/** At most one run per calendar day in this zone, started once the check passes. */
public record Schedule(ZoneId zone, ReadinessCheck readiness) {
}
