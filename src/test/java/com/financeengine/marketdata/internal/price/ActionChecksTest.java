package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.InvalidActionException;
import com.financeengine.marketdata.api.NewCorporateAction;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ActionChecksTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);
    private static final String ISIN = "INE000A01010";
    private static final String URL = "https://example.test/notice";

    @Test
    void acceptsEachKindWithItsOwnNumbers() {
        assertAccepted(action(ActionKind.SPLIT, "10", "2", null));
        assertAccepted(action(ActionKind.BONUS, "1", "2", null));
        assertAccepted(action(ActionKind.RIGHTS, null, null, "0.95"));
        assertAccepted(action(ActionKind.MERGER, null, null, null));
        assertAccepted(action(ActionKind.DEMERGER, null, null, "0.7"));
        assertAccepted(action(ActionKind.DIVIDEND, null, null, null));
    }

    @Test
    void refusesNumbersThatAreMissingWrongOrNotOfTheKind() {
        assertRefused(action(ActionKind.SPLIT, null, "2", null));
        assertRefused(action(ActionKind.SPLIT, "10", "0", null));
        assertRefused(action(ActionKind.SPLIT, "10", "10", null));
        assertRefused(action(ActionKind.SPLIT, "10", "2", "0.2"));
        assertRefused(action(ActionKind.BONUS, "1", null, null));
        assertRefused(action(ActionKind.BONUS, "-1", "1", null));
        assertRefused(action(ActionKind.RIGHTS, null, null, "0"));
        assertRefused(action(ActionKind.DIVIDEND, null, null, "1"));
        assertRefused(action(ActionKind.MERGER, "1", "2", "0.5"));
    }

    @Test
    void refusesMissingOrMalformedDetails() {
        assertRefused(null);
        assertRefused(new NewCorporateAction("bad", DAY, ActionKind.DIVIDEND, null, null, null, null, URL));
        assertRefused(new NewCorporateAction(ISIN, null, ActionKind.DIVIDEND, null, null, null, null, URL));
        assertRefused(new NewCorporateAction(ISIN, DAY, null, null, null, null, null, URL));
        assertRefused(new NewCorporateAction(ISIN, DAY, ActionKind.DIVIDEND, null, null, "bad", null, URL));
        assertRefused(new NewCorporateAction(ISIN, DAY, ActionKind.DIVIDEND, null, null, null, null, null));
        assertRefused(new NewCorporateAction(ISIN, DAY, ActionKind.DIVIDEND, null, null, null, null,
                "javascript:alert(1)"));
    }

    private static NewCorporateAction action(ActionKind kind, String from, String to, String factor) {
        return new NewCorporateAction(ISIN, DAY, kind, number(from), number(to), null, number(factor), URL);
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static void assertAccepted(NewCorporateAction action) {
        assertThatCode(() -> ActionChecks.check(action)).doesNotThrowAnyException();
    }

    private static void assertRefused(NewCorporateAction action) {
        assertThatThrownBy(() -> ActionChecks.check(action)).isInstanceOf(InvalidActionException.class);
    }
}
