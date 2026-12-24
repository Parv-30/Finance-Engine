package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteVerdict;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The body of a site, document or decision request, read as a map so that a misspelt field or a value of
 * the wrong type is refused, not dropped or converted. No refusal repeats what was sent. Whether the
 * values are acceptable is for filings to say.
 */
final class FilingsRequest {

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private final Map<?, ?> fields;

    private FilingsRequest(Map<?, ?> fields, String... names) {
        if (!Set.of(names).containsAll(fields.keySet())) {
            throw invalid("Only these fields are allowed: " + String.join(", ", names));
        }
        this.fields = fields;
    }

    /** A site entry is replaced whole, so every detail must be said, if only as null. */
    static SiteDraft site(Map<String, Object> body) {
        var site = new FilingsRequest(body, "listingUrl", "documentHosts", "termsUrl", "termsReadOn", "termsNote",
                "verdict", "riskAcceptedOn", "reactivate");
        return new SiteDraft(
                site.required("listingUrl", site.text("listingUrl")),
                site.texts("documentHosts"),
                site.said("termsUrl").text("termsUrl"),
                site.said("termsReadOn").date("termsReadOn"),
                site.said("termsNote").text("termsNote"),
                site.said("verdict").choice("verdict", SiteVerdict.class),
                site.said("riskAcceptedOn").date("riskAcceptedOn"),
                site.flag("reactivate"));
    }

    static DocumentUpdate document(Map<String, Object> body) {
        var update = new FilingsRequest(body, "kind", "publishedOn", "url");
        return new DocumentUpdate(
                update.required("kind", update.choice("kind", DocumentKind.class)),
                update.said("publishedOn").date("publishedOn"),
                update.text("url"));
    }

    static String requiredNote(Map<String, Object> body) {
        var decision = new FilingsRequest(body, "note");
        return decision.required("note", decision.text("note"));
    }

    /** Null if there is no body or no note. */
    static String note(Map<String, Object> body) {
        return body == null ? null : new FilingsRequest(body, "note").text("note");
    }

    private FilingsRequest said(String name) {
        if (!fields.containsKey(name)) {
            throw invalid(name + " is required, though it may be null");
        }
        return this;
    }

    private <T> T required(String name, T value) {
        if (value == null) {
            throw invalid(name + " is required");
        }
        return value;
    }

    private String text(String name) {
        Object value = fields.get(name);
        return value == null ? null : asText(name, value);
    }

    private List<String> texts(String name) {
        if (!(fields.get(name) instanceof List<?> values)) {
            throw invalid(name + " must be a list of text");
        }
        return values.stream().map(value -> asText(name, value)).toList();
    }

    private static String asText(String name, Object value) {
        // The database cannot store the character zero.
        if (value instanceof String text && text.indexOf('\0') < 0) {
            return text;
        }
        throw invalid(name + " must be text");
    }

    private LocalDate date(String name) {
        String text = text(name);
        if (text == null) {
            return null;
        }
        String expected = name + " must be a date as yyyy-mm-dd";
        if (!DATE.matcher(text).matches()) {
            throw invalid(expected);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeException e) {
            throw invalid(expected);
        }
    }

    private boolean flag(String name) {
        if (!fields.containsKey(name)) {
            return false;
        }
        if (fields.get(name) instanceof Boolean flag) {
            return flag;
        }
        throw invalid(name + " must be true or false");
    }

    private <E extends Enum<E>> E choice(String name, Class<E> type) {
        Object value = fields.get(name);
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

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
