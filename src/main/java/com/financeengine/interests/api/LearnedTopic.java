package com.financeengine.interests.api;

import java.math.BigDecimal;
import java.util.Map;

/**
 * @param topic the topic's slug
 * @param share this strength out of all strengths, from 0 to 1
 * @param counts how many of each signal are behind the strength
 */
public record LearnedTopic(String topic, BigDecimal strength, BigDecimal share, Map<Signal, Integer> counts) {

    public LearnedTopic {
        counts = Map.copyOf(counts);
    }
}
