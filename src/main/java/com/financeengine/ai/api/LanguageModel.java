package com.financeengine.ai.api;

/** The one way to a language model. */
public interface LanguageModel {

    /**
     * Returns a whole reply, from an earlier identical request where there is one.
     *
     * @throws ModelUnavailableException if the model cannot answer now
     * @throws ModelRejectedException if this request cannot succeed by being repeated
     * @throws ModelNotConfiguredException if the model is off or not set up
     */
    ModelReply ask(ModelRequest request);

    /**
     * Marks the reply to this request as unusable, such as one that failed the caller's checks, so
     * that an identical request is sent again, under the same limits. The call stays recorded.
     * Stands whatever the caller's transaction does; without a stored reply, nothing happens.
     */
    void discard(ModelRequest request);

    ModelState state();
}
