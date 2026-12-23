package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The body of a company request, read as a map so that a misspelt field or a value of the wrong type is
 * refused, not dropped or converted. No refusal repeats what was sent. Whether the values make an
 * acceptable company is for filings to say.
 */
final class CompanyRequest {

    /** Far more than a company has had, and few enough to store one by one. */
    private static final int MAX_ISINS = 20;

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private final Map<?, ?> fields;
    // A change replaces every detail, so there a field left out must not mean the same as null.
    private final boolean complete;

    private CompanyRequest(Map<?, ?> fields, boolean complete, String... names) {
        if (!Set.of(names).containsAll(fields.keySet())) {
            throw invalid("Only these fields are allowed: " + String.join(", ", names));
        }
        this.fields = fields;
        this.complete = complete;
    }

    static CompanyDraft toAdd(Map<String, Object> body) {
        return draft(body, false);
    }

    static CompanyDraft toReplace(Map<String, Object> body) {
        return draft(body, true);
    }

    private static CompanyDraft draft(Map<String, Object> body, boolean complete) {
        var company = new CompanyRequest(body, complete,
                "name", "industry", "status", "symbol", "note", "isins");
        return new CompanyDraft(
                company.required("name", company.text("name")),
                company.required("industry", company.choice("industry", Industry.class)),
                company.required("status", company.choice("status", ListingStatus.class)),
                company.optional("symbol"),
                company.optional("note"),
                company.isins());
    }

    private List<CompanyIsin> isins() {
        if (!(fields.get("isins") instanceof List<?> entries) || entries.size() > MAX_ISINS) {
            throw invalid("isins must be a list of at most " + MAX_ISINS);
        }
        return entries.stream().map(this::isin).toList();
    }

    private CompanyIsin isin(Object entry) {
        if (!(entry instanceof Map<?, ?> map)) {
            throw invalid("Each of isins must be an object");
        }
        var isin = new CompanyRequest(map, complete, "isin", "fromDate");
        return new CompanyIsin(isin.required("isin", isin.text("isin")), isin.date("fromDate"));
    }

    private <T> T required(String name, T value) {
        if (value == null) {
            throw invalid(name + " is required");
        }
        return value;
    }

    private String optional(String name) {
        requireIfComplete(name);
        return text(name);
    }

    private LocalDate date(String name) {
        requireIfComplete(name);
        String expected = name + " must be a date as yyyy-mm-dd";
        String text = text(name);
        if (text == null) {
            return null;
        }
        if (!DATE.matcher(text).matches()) {
            throw invalid(expected);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeException e) {
            throw invalid(expected);
        }
    }

    private void requireIfComplete(String name) {
        if (complete && !fields.containsKey(name)) {
            throw invalid(name + " is required, though it may be null");
        }
    }

    private String text(String name) {
        Object value = fields.get(name);
        if (value == null) {
            return null;
        }
        // The database cannot store the character zero.
        if (value instanceof String text && text.indexOf('\0') < 0) {
            return text;
        }
        throw invalid(name + " must be text");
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
