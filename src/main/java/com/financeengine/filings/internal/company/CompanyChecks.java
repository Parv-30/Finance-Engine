package com.financeengine.filings.internal.company;

import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.InvalidCompanyException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Refuses an unacceptable entry and tidies an acceptable one. */
final class CompanyChecks {

    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    private static final int NAME_LENGTH = 200;
    private static final int SYMBOL_LENGTH = 30;
    private static final int NOTE_LENGTH = 2000;

    private CompanyChecks() {
    }

    static CompanyDraft checked(CompanyDraft draft) {
        require(draft != null, "A company is required");
        String name = optional(draft.name(), NAME_LENGTH, "name");
        require(name != null, "A name is required");
        require(draft.industry() != null, "An industry is required");
        require(draft.status() != null, "A listing status is required");
        checkIsins(draft.isins());
        return new CompanyDraft(name, draft.industry(), draft.status(),
                optional(draft.symbol(), SYMBOL_LENGTH, "symbol"),
                optional(draft.note(), NOTE_LENGTH, "note"),
                List.copyOf(draft.isins()));
    }

    static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidCompanyException(reason);
        }
    }

    private static void checkIsins(List<CompanyIsin> isins) {
        require(isins != null && !isins.isEmpty(), "At least one ISIN is required");
        Set<String> seen = new HashSet<>();
        for (CompanyIsin entry : isins) {
            require(entry != null && entry.isin() != null && ISIN.matcher(entry.isin()).matches(),
                    "An ISIN is two capital letters, nine capital letters or digits, then a digit");
            require(seen.add(entry.isin()), "An ISIN is given twice");
        }
    }

    // Blank counts as not given.
    private static String optional(String value, int length, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String stripped = value.strip();
        require(stripped.length() <= length, "The " + field + " is longer than " + length + " characters");
        return stripped;
    }
}
