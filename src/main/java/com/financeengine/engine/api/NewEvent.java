package com.financeengine.engine.api;

/**
 * An event a step publishes.
 *
 * @param type {@code <module>.<thing-that-happened>}; an incompatible payload change is a new version
 */
public record NewEvent(String type, int version, String aggregateId, String payloadJson) {
}
