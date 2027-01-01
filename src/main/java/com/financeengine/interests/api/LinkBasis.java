package com.financeengine.interests.api;

/**
 * Why a company or fund belongs to a topic.
 *
 * @param detail the seed file's basis, the words found in the fund's name or the category line;
 *        empty for the owner's own tag
 */
public record LinkBasis(LinkSource source, String detail) {}
