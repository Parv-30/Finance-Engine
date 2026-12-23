package com.financeengine.engine.api;

/** Must answer quickly; false means try later. */
@FunctionalInterface
public interface ReadinessCheck {

    boolean isReady();
}
