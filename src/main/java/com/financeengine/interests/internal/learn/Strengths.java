package com.financeengine.interests.internal.learn;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.Signal;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.activity.Activity;
import com.financeengine.interests.internal.activity.ActivityStore;
import com.financeengine.interests.internal.activity.Toggles;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The strength of each topic, worked out afresh from the whole log, so that a repeated or late
 * event changes nothing.
 */
class Strengths {

    static final int SCALE = 12;

    private static final Logger LOG = LoggerFactory.getLogger(Strengths.class);
    private static final MathContext PRECISION = MathContext.DECIMAL128;

    private static final BigDecimal HINT = BigDecimal.valueOf(6);
    private static final BigDecimal SAVE = BigDecimal.valueOf(5);
    private static final BigDecimal SHORTLIST = BigDecimal.valueOf(3);
    private static final BigDecimal DISMISS = BigDecimal.valueOf(3);
    private static final BigDecimal OPEN = BigDecimal.ONE;

    /** @param counts how many of each signal are behind the strength */
    record Learned(BigDecimal strength, Map<Signal, Integer> counts) {
    }

    private final ActivityStore store;
    private final Supplier<List<TaggedItem>> items;
    private final TopicCatalogue catalogue;
    private final Clock clock;
    private final Decay decay;

    Strengths(ActivityStore store, Supplier<List<TaggedItem>> items, TopicCatalogue catalogue, Clock clock,
            int halfLifeDays) {
        this.store = store;
        this.items = items;
        this.catalogue = catalogue;
        this.clock = clock;
        this.decay = new Decay(halfLifeDays);
    }

    /** Only the topics with a strength above zero, in no particular order. */
    Map<String, Learned> now() {
        Tally tally = new Tally(Learning.day(clock.instant()));
        List<Activity> log = store.all();
        addHints(log, tally);
        addActions(log, tally);
        return tally.positive();
    }

    private void addHints(List<Activity> log, Tally tally) {
        List<Activity> hints = log.stream().filter(activity -> activity.kind() == Activity.Kind.HINT).toList();
        hints.stream()
                .filter(hint -> catalogue.contains(hint.topic()))
                .forEach(hint -> tally.add(hint.topic(), HINT, hint, Signal.HINT));
        long gone = hints.stream().filter(hint -> !catalogue.contains(hint.topic())).count();
        if (gone > 0) {
            LOG.warn("Ignored {} hints of topics no longer in the topic file", gone);
        }
    }

    private void addActions(List<Activity> log, Tally tally) {
        Map<ItemRef, List<String>> topics = items.get().stream().collect(Collectors.toMap(
                TaggedItem::item, item -> item.tags().stream().map(TopicTag::topic).toList()));
        Map<UUID, Long> shortlistSizes = log.stream()
                .filter(activity -> activity.kind() == Activity.Kind.SHORTLISTED)
                .collect(Collectors.groupingBy(Activity::sourceEventId, Collectors.counting()));

        for (Activity activity : log) {
            if (activity.kind() == Activity.Kind.OPENED) {
                share(activity, OPEN, Signal.OPEN, topics, tally);
            } else if (activity.kind() == Activity.Kind.SHORTLISTED) {
                BigDecimal weight = SHORTLIST.divide(
                        BigDecimal.valueOf(shortlistSizes.get(activity.sourceEventId())), PRECISION);
                share(activity, weight, Signal.SHORTLIST, topics, tally);
            }
        }
        Toggles.standing(log, Activity.Kind.SAVED, Activity.Kind.UNSAVED).values()
                .forEach(saved -> share(saved, SAVE, Signal.SAVE, topics, tally));
        Toggles.standing(log, Activity.Kind.DISMISSED, Activity.Kind.UNDISMISSED).values()
                .forEach(dismissed -> share(dismissed, DISMISS, Signal.DISMISS, topics, tally));
    }

    /** An item without topics, or no longer there, teaches nothing. */
    private static void share(Activity activity, BigDecimal weight, Signal signal,
            Map<ItemRef, List<String>> topics, Tally tally) {
        List<String> own = topics.getOrDefault(activity.item(), List.of());
        own.forEach(topic -> tally.add(topic,
                weight.divide(BigDecimal.valueOf(own.size()), PRECISION), activity, signal));
    }

    private class Tally {

        private final LocalDate today;
        private final Map<String, BigDecimal> favour = new HashMap<>();
        private final Map<String, BigDecimal> against = new HashMap<>();
        /** A shortlist counts once for a topic, however many of its companies have it. */
        private final Map<String, Map<Signal, Set<Object>>> behind = new HashMap<>();

        Tally(LocalDate today) {
            this.today = today;
        }

        void add(String topic, BigDecimal weight, Activity activity, Signal signal) {
            BigDecimal aged = weight.multiply(
                    decay.after(ChronoUnit.DAYS.between(activity.day(), today)), PRECISION);
            (signal == Signal.DISMISS ? against : favour).merge(topic, aged, BigDecimal::add);
            Object counted = signal == Signal.SHORTLIST ? activity.sourceEventId() : new Object();
            behind.computeIfAbsent(topic, any -> new EnumMap<>(Signal.class))
                    .computeIfAbsent(signal, any -> new HashSet<>())
                    .add(counted);
        }

        Map<String, Learned> positive() {
            Map<String, Learned> learned = new LinkedHashMap<>();
            // A topic only dismissed has nothing in its favour, and so no strength.
            new ArrayList<>(favour.keySet()).forEach(topic -> {
                BigDecimal strength = strength(favour.get(topic), against.getOrDefault(topic, BigDecimal.ZERO));
                if (strength.signum() > 0) {
                    Map<Signal, Integer> counts = new EnumMap<>(Signal.class);
                    behind.get(topic).forEach((signal, seen) -> counts.put(signal, seen.size()));
                    learned.put(topic, new Learned(strength, counts));
                }
            });
            return learned;
        }

        /**
         * What is for the topic, scaled by how much of all that was said of it is for it. Taking
         * dismissals away instead left topics at zero and lists empty (RFC 0008, section 3).
         */
        private BigDecimal strength(BigDecimal inFavour, BigDecimal dismissed) {
            return inFavour.multiply(inFavour, PRECISION)
                    .divide(inFavour.add(dismissed), PRECISION)
                    .setScale(SCALE, RoundingMode.HALF_UP);
        }
    }
}
