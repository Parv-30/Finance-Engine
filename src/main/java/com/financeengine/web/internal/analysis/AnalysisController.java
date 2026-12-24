package com.financeengine.web.internal.analysis;

import com.financeengine.research.api.AnalysisState;
import com.financeengine.research.api.ExplanationPreview;
import com.financeengine.research.api.Explanations;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class AnalysisController {

    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    private final Explanations explanations;

    AnalysisController(Explanations explanations) {
        this.explanations = explanations;
    }

    // The records of research hold only what is to be shown, so they are sent as they are.
    @GetMapping("/analysis/state")
    AnalysisState state() {
        return explanations.modelState();
    }

    @GetMapping("/companies/{id}/explanation/preview")
    ExplanationPreview preview(@PathVariable UUID id) {
        return explanations.preview(id).orElseThrow(() -> noCompany(id));
    }

    /** Sends nothing but what the preview showed: its hash is the owner's confirmation. */
    @PostMapping("/companies/{id}/explanation")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedExplanationResponse request(@PathVariable UUID id,
            @RequestBody Map<String, Object> body) {
        return explanations.request(id, confirmedHash(body))
                .map(StartedExplanationResponse::new)
                .orElseThrow(() -> noCompany(id));
    }

    @GetMapping("/companies/{id}/explanation")
    ExplanationResponse latest(@PathVariable UUID id) {
        return explanations.latest(id)
                .map(ExplanationResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "There is no explanation of this company"));
    }

    // Read as a map, so that another field or type is refused, not dropped or converted.
    private static String confirmedHash(Map<String, Object> body) {
        if (body.keySet().equals(Set.of("contentHash"))
                && body.get("contentHash") instanceof String hash && HASH.matcher(hash).matches()) {
            return hash;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Send only contentHash, as the preview gave it");
    }

    private static ResponseStatusException noCompany(UUID id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no company " + id);
    }
}
