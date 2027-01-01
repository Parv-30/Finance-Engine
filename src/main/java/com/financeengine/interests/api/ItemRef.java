package com.financeengine.interests.api;

/** @param id the company's UUID or the fund's scheme code */
public record ItemRef(ItemType type, String id) {}
