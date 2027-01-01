package com.financeengine.interests.internal.activity;

import com.financeengine.interests.api.ItemRef;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What is saved or dismissed now: the later of doing and undoing holds. */
public final class Toggles {

    private Toggles() {
    }

    /**
     * The items for which {@code done} was not undone, each with the row that did it, oldest first.
     *
     * @param log in the order written
     */
    public static Map<ItemRef, Activity> standing(List<Activity> log, Activity.Kind done, Activity.Kind undone) {
        Map<ItemRef, Activity> standing = new LinkedHashMap<>();
        for (Activity activity : log) {
            if (activity.kind() == done) {
                standing.putIfAbsent(activity.item(), activity);
            } else if (activity.kind() == undone) {
                standing.remove(activity.item());
            }
        }
        return standing;
    }
}
