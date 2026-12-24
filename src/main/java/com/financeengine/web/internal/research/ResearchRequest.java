package com.financeengine.web.internal.research;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.ScreenRules;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The body of a screening request, read as a map so that a misspelt or missing field or a value of
 * the wrong type is refused, not dropped, defaulted or converted. No refusal repeats what was sent.
 * Whether the values make usable rules and names is for research to say.
 */
final class ResearchRequest {

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,3}(\\.[0-9]{1,4})?");

    private final Map<?, ?> fields;

    private ResearchRequest(Map<?, ?> fields, String... names) {
        if (!Set.of(names).containsAll(fields.keySet())) {
            throw invalid("Only these fields are allowed: " + String.join(", ", names));
        }
        this.fields = fields;
    }

    static ResearchRequest of(Map<String, Object> body, String... names) {
        return new ResearchRequest(body, names);
    }

    String name() {
        // The database cannot store the character zero.
        if (fields.get("name") instanceof String name && name.indexOf('\0') < 0) {
            return name;
        }
        throw invalid("name must be text");
    }

    LocalDate asOf() {
        String expected = "asOf must be a date as yyyy-mm-dd";
        if (fields.get("asOf") instanceof String text && DATE.matcher(text).matches()) {
            try {
                return LocalDate.parse(text);
            } catch (DateTimeException e) {
                throw invalid(expected);
            }
        }
        throw invalid(expected);
    }

    ScreenRules rules() {
        if (!(fields.get("rules") instanceof Map<?, ?> map)) {
            throw invalid("rules must be an object");
        }
        var rules = new ResearchRequest(map,
                "industries", "minimumScores", "excludedWarnings", "excludeStale");
        return new ScreenRules(rules.choices("industries", Industry.class),
                rules.minimumScores(),
                rules.choices("excludedWarnings", CompanyWarning.class),
                rules.flag("excludeStale"));
    }

    private Map<Component, BigDecimal> minimumScores() {
        if (!(fields.get("minimumScores") instanceof Map<?, ?> scores)) {
            throw invalid("minimumScores must be an object");
        }
        Map<Component, BigDecimal> minimums = new EnumMap<>(Component.class);
        scores.forEach((component, score) -> {
            if (!(score instanceof String text && DECIMAL.matcher(text).matches())) {
                throw invalid("Each of minimumScores must be a decimal in a string");
            }
            minimums.put(choice("minimumScores", component, Component.class),
                    new BigDecimal(text));
        });
        return minimums;
    }

    private <E extends Enum<E>> Set<E> choices(String name, Class<E> type) {
        if (!(fields.get(name) instanceof List<?> values)) {
            throw invalid(name + " must be a list");
        }
        return values.stream()
                .map(value -> choice(name, value, type))
                .collect(Collectors.toSet());
    }

    private boolean flag(String name) {
        if (fields.get(name) instanceof Boolean flag) {
            return flag;
        }
        throw invalid(name + " must be true or false");
    }

    private static <E extends Enum<E>> E choice(String name, Object value, Class<E> type) {
        for (E choice : type.getEnumConstants()) {
            if (choice.name().equals(value)) {
                return choice;
            }
        }
        throw invalid(name + " has a value that is not allowed");
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
