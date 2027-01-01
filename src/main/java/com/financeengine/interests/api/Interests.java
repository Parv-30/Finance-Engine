package com.financeengine.interests.api;

import java.util.List;

/** What the owner is interested in: told by a hint, learned from actions. */
public interface Interests {

    InterestProfile profile();

    /**
     * The topics a typed hint points to. The text is neither stored nor logged.
     *
     * @param useModel also ask the language model, if that is switched on
     * @throws InvalidInterestException unless the text has 1 to 200 characters
     */
    HintMatch match(String text, boolean useModel);

    /**
     * Replaces the earlier hint.
     *
     * @throws InvalidInterestException unless there are 1 to 5 known topics
     */
    void setHint(List<String> topics);

    /** @throws ItemNotFoundException if there is no such company or fund */
    void record(ActivityKind kind, ItemRef item);

    /** Erases everything learned. Company tags stay. */
    void reset();
}
