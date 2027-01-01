package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.Signal;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What the activity says: the items set aside, and what each interest was learned from. */
final class History {

    private final List<ActivityRow> activities;
    private final Set<ItemRef> saved;
    private final Set<ItemRef> dismissed;

    History(List<ActivityRow> activities) {
        this.activities = activities;
        saved = standing("SAVED", "UNSAVED");
        dismissed = standing("DISMISSED", "UNDISMISSED");
    }

    /** Saved and dismissed items are not suggested. */
    Set<ItemRef> setAside() {
        return Stream.concat(saved.stream(), dismissed.stream()).collect(Collectors.toSet());
    }

    /**
     * How many of each signal are behind the topic, in the order of the signals below.
     *
     * @param topics the topics of each item
     */
    Map<Signal, Integer> counts(String topic, Map<ItemRef, Set<String>> topics) {
        Map<Signal, Integer> counts = new LinkedHashMap<>();
        // A later hint replaces the earlier one, and all the topics of a hint share its time.
        Instant newestHint = of("HINT").map(ActivityRow::at).max(Comparator.naturalOrder()).orElse(null);
        put(counts, Signal.HINT, of("HINT")
                .filter(row -> row.at().equals(newestHint) && topic.equals(row.topic())));
        put(counts, Signal.OPEN, tagged(of("OPENED").map(ActivityRow::item), topic, topics));
        put(counts, Signal.SAVE, tagged(saved.stream(), topic, topics));
        put(counts, Signal.SHORTLIST, of("SHORTLISTED")
                .filter(row -> has(row.item(), topic, topics))
                .map(ActivityRow::sourceEventId)
                .distinct());
        put(counts, Signal.DISMISS, tagged(dismissed.stream(), topic, topics));
        return counts;
    }

    /** The items whose latest of the two kinds is the first one. */
    private Set<ItemRef> standing(String kind, String undo) {
        Set<ItemRef> items = new HashSet<>();
        for (ActivityRow row : activities) {
            if (row.kind().equals(kind)) {
                items.add(row.item());
            } else if (row.kind().equals(undo)) {
                items.remove(row.item());
            }
        }
        return items;
    }

    private Stream<ActivityRow> of(String kind) {
        return activities.stream().filter(row -> Objects.equals(row.kind(), kind));
    }

    private static Stream<ItemRef> tagged(Stream<ItemRef> items, String topic, Map<ItemRef, Set<String>> topics) {
        return items.filter(item -> has(item, topic, topics));
    }

    private static boolean has(ItemRef item, String topic, Map<ItemRef, Set<String>> topics) {
        return topics.getOrDefault(item, Set.of()).contains(topic);
    }

    private static void put(Map<Signal, Integer> counts, Signal signal, Stream<?> behind) {
        int count = (int) behind.count();
        if (count > 0) {
            counts.put(signal, count);
        }
    }
}
