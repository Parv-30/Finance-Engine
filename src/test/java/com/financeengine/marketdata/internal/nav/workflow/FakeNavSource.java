package com.financeengine.marketdata.internal.nav.workflow;

import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** A source in memory. A history file has one row for each day asked for. */
final class FakeNavSource implements NavSource {

    record Range(LocalDate from, LocalDate to) {
    }

    final List<Range> ranges = new ArrayList<>();
    boolean online = true;
    IOException failure;
    int downloads;

    @Override
    public NavFile fetchLatest() throws IOException {
        return fetch("latest");
    }

    @Override
    public NavFile fetchHistory(LocalDate from, LocalDate to) throws IOException {
        NavFile file = fetch("history-" + from + "-" + to);
        ranges.add(new Range(from, to));
        return file;
    }

    @Override
    public NavFile fetchPastRange(LocalDate from, LocalDate to) throws IOException {
        return fetchHistory(from, to);
    }

    @Override
    public ParsedNavFile read(NavLayout layout, String path) {
        Range range = ranges.getLast();
        List<NavRow> rows = range.from().datesUntil(range.to().plusDays(1))
                .map(date -> new NavRow(2, "row " + date, 1, null, null, "Made-up Fund", null, null,
                        BigDecimal.TEN, date))
                .toList();
        return new ParsedNavFile(layout, rows, List.of());
    }

    @Override
    public Reader text(String path) {
        return new StringReader("");
    }

    @Override
    public boolean isOnline() {
        return online;
    }

    @Override
    public boolean isHistoryOnline() {
        return online;
    }

    private NavFile fetch(String name) throws IOException {
        downloads++;
        if (failure != null) {
            throw failure;
        }
        return new NavFile(name, "http://127.0.0.1/" + name, name + ".gz", 1, Instant.EPOCH);
    }
}
