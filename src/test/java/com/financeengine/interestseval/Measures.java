package com.financeengine.interestseval;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/** The arithmetic of the evaluation. These are measurements, not money, so {@code double} will do. */
final class Measures {

    private Measures() {
    }

    /** The liked items among the first ten shown, out of ten: a place left empty is a miss. */
    static double precisionAt10(List<String> shown, Set<String> liked) {
        return shown.stream().limit(10).filter(liked::contains).count() / 10.0;
    }

    /** The expected precision of ten items picked at random from those not saved or dismissed. */
    static double randomPrecision(Collection<String> all, Set<String> liked, Set<String> setAside) {
        long left = all.stream().filter(item -> !setAside.contains(item)).count();
        long likedLeft = all.stream().filter(item -> !setAside.contains(item) && liked.contains(item)).count();
        return left == 0 ? 0 : (double) likedLeft / left;
    }

    /** Nearest rank. */
    static double percentile(List<Double> values, int percent) {
        List<Double> sorted = values.stream().sorted().toList();
        return sorted.get((int) Math.ceil(sorted.size() * percent / 100.0) - 1);
    }

    static double mean(Collection<? extends Number> values) {
        return values.stream().mapToDouble(Number::doubleValue).average().orElse(0);
    }
}
