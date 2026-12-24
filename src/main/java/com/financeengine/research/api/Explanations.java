package com.financeengine.research.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Plain-words explanations of one company's figures and scores, written by a language model from
 * what code worked out (RFC 0006). Every method is empty if there is no such company.
 *
 * <p>{@link #preview} and {@link #request} throw {@link ExplanationUnavailableException} when
 * there is nothing to explain, and {@link ScreeningUnavailableException} as scoring does.
 */
public interface Explanations {

    AnalysisState modelState();

    /** What would be sent. Nothing is sent. */
    Optional<ExplanationPreview> preview(UUID companyId);

    /**
     * Starts writing an explanation of the previewed text, and gives the run's id.
     *
     * @param contentHash the one of the preview the owner confirmed
     * @throws ExplanationChangedException if the text is no longer the one previewed
     * @throws ExplanationUnavailableException also while the model is off or not set up
     */
    Optional<UUID> request(UUID companyId, String contentHash);

    /** The newest; also empty while there is none. */
    Optional<Explanation> latest(UUID companyId);
}
