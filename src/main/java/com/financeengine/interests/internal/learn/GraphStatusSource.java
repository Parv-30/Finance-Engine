package com.financeengine.interests.internal.learn;

import com.financeengine.interests.api.GraphStatus;

/** How the graph stands, for the profile. While there is no such bean, the graph is off. */
public interface GraphStatusSource {

    GraphStatus status();
}
