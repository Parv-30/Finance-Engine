package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.Interests;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/interests")
class InterestsController {

    private final Interests interests;

    InterestsController(Interests interests) {
        this.interests = interests;
    }

    @GetMapping
    ProfileResponse profile() {
        return ProfileResponse.of(interests.profile());
    }

    /** A POST so that the typed text is never in an address. Nothing is stored. */
    @PostMapping("/hint/match")
    HintMatchResponse match(@RequestBody Map<String, Object> body) {
        var request = RequestFields.of(body, "text", "useModel");
        return HintMatchResponse.of(interests.match(request.text("text"), request.flag("useModel")));
    }

    @PutMapping("/hint")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setHint(@RequestBody Map<String, Object> body) {
        interests.setHint(RequestFields.of(body, "topics").texts("topics"));
    }

    @PostMapping("/activity")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void record(@RequestBody Map<String, Object> body) {
        var request = RequestFields.of(body, "kind", "type", "id");
        interests.record(request.choice("kind", ActivityKind.class),
                new ItemRef(request.choice("type", ItemType.class), request.text("id")));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset() {
        interests.reset();
    }
}
