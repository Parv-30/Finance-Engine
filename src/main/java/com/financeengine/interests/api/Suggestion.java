package com.financeengine.interests.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param match how well the item matches the interests; not a judgement of the item
 * @param reason filled from a fixed template, never written by a model
 */
public record Suggestion(ItemRef item, String name, BigDecimal match, String reason, List<PathStep> path) {

    public Suggestion {
        path = List.copyOf(path);
    }
}
