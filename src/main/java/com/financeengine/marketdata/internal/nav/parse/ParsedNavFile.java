package com.financeengine.marketdata.internal.nav.parse;

import java.util.List;

/** The data rows of a file, each either readable or not. Blank and heading lines are left out. */
public record ParsedNavFile(NavLayout layout, List<NavRow> rows, List<HeldLine> unreadable) {

    public ParsedNavFile {
        rows = List.copyOf(rows);
        unreadable = List.copyOf(unreadable);
    }

    public int dataRows() {
        return rows.size() + unreadable.size();
    }
}
