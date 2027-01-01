package com.financeengine.web.internal.portfolio;

import com.financeengine.portfolio.api.ChangeAction;
import com.financeengine.portfolio.api.EntryChange;
import java.util.Map;

record ChangeResponse(String at, ChangeAction action, boolean automatic, Map<String, String> before,
        Map<String, String> after) {

    static ChangeResponse of(EntryChange change) {
        return new ChangeResponse(change.changedAt().toString(), change.action(), change.automatic(),
                change.before(), change.after());
    }
}
