package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.NewCorporateAction;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The body of a new corporate action, read as a map so that a misspelt field or a value of the wrong
 * type is refused, not dropped or converted. No refusal repeats what was sent. Whether the values make
 * an acceptable action is for marketdata to say.
 */
final class ActionRequest {

    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,12}(\\.[0-9]{1,8})?");
    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final String[] NAMES =
            {"isin", "exDate", "kind", "ratioFrom", "ratioTo", "newIsin", "factor", "sourceUrl"};

    private final Map<String, Object> body;

    private ActionRequest(Map<String, Object> body) {
        this.body = body;
    }

    static NewCorporateAction read(Map<String, Object> body) {
        if (!Set.of(NAMES).containsAll(body.keySet())) {
            throw invalid("Only these fields are allowed: " + String.join(", ", NAMES));
        }
        var request = new ActionRequest(body);
        return new NewCorporateAction(
                required("isin", request.text("isin")),
                required("exDate", request.date("exDate")),
                required("kind", request.kind("kind")),
                request.decimal("ratioFrom"),
                request.decimal("ratioTo"),
                request.text("newIsin"),
                request.decimal("factor"),
                required("sourceUrl", request.text("sourceUrl")));
    }

    private static <T> T required(String name, T value) {
        if (value == null) {
            throw invalid(name + " is required");
        }
        return value;
    }

    private String text(String name) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        // The database cannot store the character zero.
        if (value instanceof String text && text.indexOf('\0') < 0) {
            return text;
        }
        throw invalid(name + " must be text");
    }

    private BigDecimal decimal(String name) {
        String text = matching(name, DECIMAL, "a plain decimal number in a string");
        return text == null ? null : new BigDecimal(text);
    }

    private LocalDate date(String name) {
        String expected = "a date as yyyy-mm-dd";
        String text = matching(name, DATE, expected);
        try {
            return text == null ? null : LocalDate.parse(text);
        } catch (DateTimeException e) {
            throw invalid(name + " must be " + expected);
        }
    }

    private String matching(String name, Pattern pattern, String expected) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof String text && pattern.matcher(text).matches()) {
            return text;
        }
        throw invalid(name + " must be " + expected);
    }

    private ActionKind kind(String name) {
        Object value = body.get(name);
        if (value == null) {
            return null;
        }
        for (ActionKind kind : ActionKind.values()) {
            if (kind.name().equals(value)) {
                return kind;
            }
        }
        throw invalid(name + " is not one of the allowed values");
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
