package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.ItemRef;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the activity table.
 *
 * @param item null for a hint
 * @param topic only for a hint
 * @param sourceEventId only for a shortlist
 */
record ActivityRow(String kind, ItemRef item, String topic, Instant at, UUID sourceEventId) {}
