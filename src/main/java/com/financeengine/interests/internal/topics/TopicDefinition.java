package com.financeengine.interests.internal.topics;

import java.util.List;

/** A topic as the topic file gives it. */
record TopicDefinition(String slug, String name, List<String> words, List<String> related,
        List<String> fundWords, List<String> categories) {
}
