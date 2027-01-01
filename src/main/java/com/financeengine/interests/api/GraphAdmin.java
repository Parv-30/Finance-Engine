package com.financeengine.interests.api;

public interface GraphAdmin {

    /** @throws GraphOffException when the graph is off */
    void rebuild();
}
