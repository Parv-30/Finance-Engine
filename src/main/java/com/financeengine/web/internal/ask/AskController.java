package com.financeengine.web.internal.ask;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AskController {

    private static final int MAX_LENGTH = 300;

    private final AskService ask;

    AskController(AskService ask) {
        this.ask = ask;
    }

    @PostMapping("/api/v1/ask")
    Answer ask(@RequestBody Map<String, Object> body) {
        if (body.get("question") instanceof String question && !question.isBlank()
                && question.length() <= MAX_LENGTH) {
            return ask.answer(question);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "question must be text of 1 to " + MAX_LENGTH + " characters");
    }
}
