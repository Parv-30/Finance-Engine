package com.financeengine.web.internal.interests;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A body read as a map, so that a misspelt or missing field or a value of the wrong type is refused,
 * not dropped, defaulted or converted. No refusal repeats what was sent.
 */
final class RequestFields {

    private final Map<String, Object> fields;

    private RequestFields(Map<String, Object> fields) {
        this.fields = fields;
    }

    static RequestFields of(Map<String, Object> body, String... names) {
        if (!Set.of(names).containsAll(body.keySet())) {
            throw invalid("Only these fields are allowed: " + String.join(", ", names));
        }
        return new RequestFields(body);
    }

    String text(String name) {
        if (fields.get(name) instanceof String text) {
            return text;
        }
        throw invalid(name + " must be text");
    }

    boolean flag(String name) {
        if (fields.get(name) instanceof Boolean flag) {
            return flag;
        }
        throw invalid(name + " must be true or false");
    }

    List<String> texts(String name) {
        if (fields.get(name) instanceof List<?> values && values.stream().allMatch(String.class::isInstance)) {
            return values.stream().map(String.class::cast).toList();
        }
        throw invalid(name + " must be a list of text");
    }

    <E extends Enum<E>> E choice(String name, Class<E> type) {
        for (E choice : type.getEnumConstants()) {
            if (choice.name().equals(fields.get(name))) {
                return choice;
            }
        }
        throw invalid(name + " has a value that is not allowed");
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
