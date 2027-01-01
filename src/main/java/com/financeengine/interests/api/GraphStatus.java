package com.financeengine.interests.api;

import java.time.Instant;
import java.util.Optional;

/** @param lastSynced empty if never */
public record GraphStatus(GraphState state, Optional<Instant> lastSynced) {}
