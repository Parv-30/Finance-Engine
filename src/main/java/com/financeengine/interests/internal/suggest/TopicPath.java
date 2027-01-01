package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.LinkBasis;

/**
 * @param itemTopic a topic of the item
 * @param viaTopic the topic of interest: the item's topic itself, or one related to it
 * @param basis why the item belongs to its topic
 */
public record TopicPath(ItemRef item, String itemTopic, String viaTopic, LinkBasis basis) {}
