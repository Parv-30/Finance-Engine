package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReadDetail;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadSection;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Remembers what it was asked, and answers with made-up reads. */
class StandInReads implements Reads {

    static final String SHEET = "isin,made up\n";
    static final byte[] IMAGE = {(byte) 0x89, 'P', 'N', 'G'};

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;

    @Override
    public ReadStarted start(UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages) {
        take(documentId, periodEnd, basis, pages);
        return new ReadStarted(StandInFilings.ID, StandInFilings.OTHER);
    }

    @Override
    public List<ReadRecord> reads(int limit) {
        take(limit);
        return List.of(record());
    }

    @Override
    public ReadDetail read(UUID id) {
        take(id);
        return new ReadDetail(record(), List.of(
                new ReadLine(Item.EQUITY, ReadSection.BALANCE_SHEET, 2, "Equity 1,000", "1,000", null,
                        new BigDecimal("1E+3"), new BigDecimal("1E+7"), "a doubt"),
                new ReadLine(null, ReadSection.PROFIT_AND_LOSS, 3, "Sundry 7", "7", "6", null, null, null)));
    }

    @Override
    public String sheet(UUID readId) {
        take(readId);
        return SHEET;
    }

    @Override
    public byte[] pageImage(UUID documentId, int page) {
        take(documentId, page);
        return IMAGE;
    }

    private void take(Object... values) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(Arrays.asList(values));
    }

    private static ReadRecord record() {
        return new ReadRecord(StandInFilings.ID, StandInFilings.OTHER, LocalDate.of(2025, 3, 31), Basis.STANDALONE,
                new ReadPages(List.of(2), List.of(3)), ReadStatus.HELD, List.of("a problem"), "7",
                StandInFilings.OTHER, Instant.parse("2025-05-02T03:04:05Z"), StandInFilings.ID);
    }
}
