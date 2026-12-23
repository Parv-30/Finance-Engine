package com.financeengine.research.api;

import java.util.Optional;

/** The rule a company failed, or what was unknown about it. */
public record ScreenReason(Kind kind, Optional<Component> component,
        Optional<CompanyWarning> warning) {

    public enum Kind {
        INDUSTRY, MINIMUM_SCORE, EXCLUDED_WARNING, STALE_DATA, INSURER, SCORE_UNKNOWN,
        WARNING_UNKNOWN
    }

    public static ScreenReason industry() {
        return plain(Kind.INDUSTRY);
    }

    public static ScreenReason staleData() {
        return plain(Kind.STALE_DATA);
    }

    public static ScreenReason insurer() {
        return plain(Kind.INSURER);
    }

    public static ScreenReason minimumScore(Component component) {
        return new ScreenReason(Kind.MINIMUM_SCORE, Optional.of(component), Optional.empty());
    }

    public static ScreenReason scoreUnknown(Component component) {
        return new ScreenReason(Kind.SCORE_UNKNOWN, Optional.of(component), Optional.empty());
    }

    public static ScreenReason excludedWarning(CompanyWarning warning) {
        return new ScreenReason(Kind.EXCLUDED_WARNING, Optional.empty(), Optional.of(warning));
    }

    public static ScreenReason warningUnknown(CompanyWarning warning) {
        return new ScreenReason(Kind.WARNING_UNKNOWN, Optional.empty(), Optional.of(warning));
    }

    private static ScreenReason plain(Kind kind) {
        return new ScreenReason(kind, Optional.empty(), Optional.empty());
    }
}
