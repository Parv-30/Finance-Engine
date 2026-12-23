package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.InvalidActionException;
import com.financeengine.marketdata.api.NewCorporateAction;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;

/** Refuses an action that could not be applied correctly. */
final class ActionChecks {

    private static final int URL_LENGTH = 2000;

    private ActionChecks() {
    }

    static void check(NewCorporateAction action) {
        require(action != null, "An action is required");
        require(Isins.isWellFormed(action.isin()), "A valid ISIN is required");
        require(action.newIsin() == null || Isins.isWellFormed(action.newIsin()), "The new ISIN is not an ISIN");
        require(action.exDate() != null, "An ex date is required");
        require(action.kind() != null, "A kind is required");
        require(isWebAddress(action.sourceUrl()), "An http or https source address is required");
        checkNumbers(action);
    }

    private static void checkNumbers(NewCorporateAction action) {
        boolean noRatios = action.ratioFrom() == null && action.ratioTo() == null;
        switch (action.kind()) {
            case SPLIT, BONUS -> {
                require(isPositive(action.ratioFrom()) && isPositive(action.ratioTo()),
                        "A split or bonus needs two numbers above zero");
                require(action.factor() == null, "A split or bonus takes no factor");
                require(action.kind() != ActionKind.SPLIT
                        || action.ratioFrom().compareTo(action.ratioTo()) != 0, "A split changes the face value");
            }
            case RIGHTS, MERGER, DEMERGER -> {
                require(noRatios, "Only a split or bonus takes ratios");
                require(action.factor() == null || isPositive(action.factor()), "A factor is above zero");
            }
            case DIVIDEND -> require(noRatios && action.factor() == null, "A dividend takes no numbers");
        }
    }

    private static boolean isPositive(BigDecimal number) {
        return number != null && number.signum() > 0;
    }

    private static boolean isWebAddress(String text) {
        if (text == null || text.length() > URL_LENGTH) {
            return false;
        }
        try {
            URI url = new URI(text);
            return ("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
                    && url.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidActionException(reason);
        }
    }
}
