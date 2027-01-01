package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;

record TopicTagResponse(String topic, LinkSource source, String detail) {

    static TopicTagResponse of(TopicTag tag) {
        return new TopicTagResponse(tag.topic(), tag.basis().source(), tag.basis().detail());
    }
}
