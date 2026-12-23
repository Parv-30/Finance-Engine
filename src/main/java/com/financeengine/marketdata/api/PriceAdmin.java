package com.financeengine.marketdata.api;

import java.util.List;

/** The changes the owner makes to prices and corporate actions. */
public interface PriceAdmin {

    /** Imports every CSV file in the inbox. Importing a file again adds nothing. */
    PriceImport importInbox();

    /** Those of any of the ISINs, cancelled ones included, oldest ex date first. */
    List<CorporateAction> actions(List<String> isins);

    /**
     * Adding an action that is already recorded returns the recorded one.
     *
     * @throws InvalidActionException if the action is not acceptable
     * @throws ActionNotAllowedException if a different action of this kind is recorded for the ISIN
     *         and date
     */
    CorporateAction addAction(NewCorporateAction action);

    /**
     * Cancelling a cancelled action leaves it as it is.
     *
     * @throws ActionNotFoundException if there is no such action
     */
    CorporateAction cancelAction(long id);
}
