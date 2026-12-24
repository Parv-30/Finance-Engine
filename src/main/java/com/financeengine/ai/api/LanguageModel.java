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

    ModelState state();
}
