package com.financeengine.interestseval;

import com.financeengine.interests.api.ActivityKind;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * A made-up person with three hidden topics of taste, who hints at one of them and then acts on what
 * is shown. One judgement in five is the wrong way round.
 */
final class SimulatedOwner {

    private static final int TASTES = 3;
    private static final double NOISE = 0.2;

    private final Random random;
    private final Set<String> taste = new LinkedHashSet<>();
    private final String hint;

    SimulatedOwner(long seed) {
        random = new Random(seed);
        // The first draws of neighbouring seeds are much alike.
        random.setSeed(random.nextLong() ^ seed * 0x9E3779B97F4A7C15L);
        while (taste.size() < TASTES) {
            taste.add(MadeUpData.pick(random, MadeUpData.TOPICS));
        }
        hint = MadeUpData.pick(random, List.copyOf(taste));
    }

    Set<String> taste() {
        return taste;
    }

    String hint() {
        return hint;
    }

    /** Which of the items shown is acted on. */
    int chooses(int shown) {
        return random.nextInt(shown);
    }

    /** Liked: saves or opens it. Not liked: "not for me". */
    ActivityKind actsOn(boolean liked) {
        boolean seenAsLiked = liked ^ random.nextDouble() < NOISE;
        if (!seenAsLiked) {
            return ActivityKind.DISMISSED;
        }
        return random.nextBoolean() ? ActivityKind.SAVED : ActivityKind.OPENED;
    }
}
