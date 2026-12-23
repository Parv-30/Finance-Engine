package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.time.LocalDate;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** The payload of {@code marketdata.nav-updated}, version 1. */
public record NavUpdated(NavLayout source, String fileSha256, LocalDate fromDate, LocalDate toDate,
        int inserted, int held) {

    private static final String TYPE = "marketdata.nav-updated";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The event a load publishes; none if it adds no price. */
    public static List<NewEvent> events(NavLayout layout, NavFile file, NavLoad load) {
        if (load.counts().inserted() == 0) {
            return List.of();
        }
        var updated = new NavUpdated(layout, file.sha256(), load.fromDate().orElseThrow(),
                load.toDate().orElseThrow(), load.counts().inserted(), load.counts().held());
        return List.of(new NewEvent(TYPE, 1, file.sha256(), JSON.writeValueAsString(updated)));
    }
}
