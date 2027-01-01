package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.internal.topics.TaggedItem;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * How well one item matches the interests.
 *
 * @param value the sum over the item's topics of the best path's worth, divided by the square root of
 *        the number of the item's topics
 * @param best the path worth the most, which the reason gives
 */
record Match(TaggedItem item, BigDecimal value, TopicPath best) {

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal RELATED_WEIGHT = new BigDecimal("0.5");
    // Places at which two matches are the same, so that rounding does not decide the order.
    private static final int COMPARED_PLACES = 12;

    private record Worth(BigDecimal value, TopicPath path) {
    }

    /**
     * Empty if no path leads to a topic the item has.
     *
     * @param paths those to this item
     * @param shares by topic of interest
     */
    static Optional<Match> of(TaggedItem item, List<TopicPath> paths, Map<String, BigDecimal> shares) {
        Map<String, Worth> byTopic = new HashMap<>();
        paths.stream()
                .filter(path -> shares.containsKey(path.viaTopic()))
                .forEach(path -> byTopic.merge(path.itemTopic(), worth(path, shares),
                        (one, other) -> order().compare(one, other) <= 0 ? one : other));
        // In the order of the item's tags, which also leaves out a path to a tag it no longer has.
        List<Worth> counted = item.tags().stream()
                .map(tag -> byTopic.get(tag.topic()))
                .filter(worth -> worth != null)
                .toList();
        if (counted.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal sum = counted.stream().map(Worth::value).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal value = sum.divide(BigDecimal.valueOf(item.tags().size()).sqrt(PRECISION), PRECISION)
                .setScale(COMPARED_PLACES, RoundingMode.HALF_UP);
        TopicPath best = counted.stream().min(order()).orElseThrow().path();
        return Optional.of(new Match(item, value, best));
    }

    private static Worth worth(TopicPath path, Map<String, BigDecimal> shares) {
        BigDecimal share = shares.get(path.viaTopic());
        return new Worth(direct(path) ? share : share.multiply(RELATED_WEIGHT), path);
    }

    private static boolean direct(TopicPath path) {
        return path.viaTopic().equals(path.itemTopic());
    }

    /** Best first: the most worth, then a direct path, then by topic so that the choice is fixed. */
    private static Comparator<Worth> order() {
        return Comparator.comparing(Worth::value, Comparator.reverseOrder())
                .thenComparing(worth -> !direct(worth.path()))
                .thenComparing(worth -> worth.path().viaTopic());
    }
}
