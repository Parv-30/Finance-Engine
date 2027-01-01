package com.financeengine.web.internal.portfolio;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The fields of a request body, read as a map so that a misspelt field or a value of the wrong type is
 * refused, not dropped or converted. No refusal repeats what was sent.
 */
final class RequestFields {

    /** Wider than any value the portfolio accepts, and too narrow to be costly to work with. */
    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,12}(\\.[0-9]{1,8})?");

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private static final Pattern ID =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Far more than the payments of many years of SIPs. */
    private static final int MOST_IDS = 10_000;

    private final Map<String, Object> body;

    private RequestFields(Map<String, Object> body) {
        this.body = body;
    }

    static RequestFields of(Map<String, Object> body, String... names) {
        if (!Set.of(names).containsAll(body.keySet())) {
            throw invalid("The body may hold only " + String.join(", ", names));
        }
        return new RequestFields(body);
    }

    /** For a field whose null means something, so that leaving it out cannot mean the same. */
    void requirePresent(String name) {
        if (!body.containsKey(name)) {
            throw invalid(name + " is required, though it may be null");
        }
    }

    <T> T required(String name, T value) {
        if (value == null) {
            throw invalid(name + " is required");
        }
        return value;
    }

    Integer integer(String name) {
        Object value = body.get(name);
        if (value == null || value instanceof Integer) {
            return (Integer) value;
        }
        throw invalid(name + " must be a whole number");
    }

    Boolean flag(String name) {
        Object value = body.get(name);
        if (value == null || value instanceof Boolean) {
            return (Boolean) value;
        }
        throw invalid(name + " must be true or false");
    }

    BigDecimal decimal(String name) {
        String text = text(name, DECIMAL, "a plain decimal number in a string");
        return text == null ? null : new BigDecimal(text);
    }

    LocalDate date(String name) {
        String expected = "a date as yyyy-mm-dd";
        String text = text(name, DATE, expected);
        try {
            return text == null ? null : LocalDate.parse(text);
        } catch (DateTimeException e) {
            throw invalid(name + " must be " + expected);
        }
    }

    /** Null if left out; an empty list is refused. */
    List<UUID> ids(String name) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof List<?> list && !list.isEmpty() && list.size() <= MOST_IDS
                && list.stream().allMatch(id -> id instanceof String text && ID.matcher(text).matches())) {
            return list.stream().map(id -> UUID.fromString((String) id)).toList();
        }
        throw invalid(name + " must be a list of entry IDs");
    }

    /** A key sent in a header; null if none was sent. */
    static UUID key(String name, String value) {
        if (value == null) {
            return null;
        }
        if (ID.matcher(value).matches()) {
            return UUID.fromString(value);
        }
        throw invalid(name + " must be a UUID");
    }

    <E extends Enum<E>> E choice(String name, Class<E> type) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        for (E choice : type.getEnumConstants()) {
            if (choice.name().equals(value)) {
                return choice;
            }
        }
        throw invalid(name + " is not one of the allowed values");
    }

    private String text(String name, Pattern pattern, String expected) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof String text && pattern.matcher(text).matches()) {
            return text;
        }
        throw invalid(name + " must be " + expected);
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
