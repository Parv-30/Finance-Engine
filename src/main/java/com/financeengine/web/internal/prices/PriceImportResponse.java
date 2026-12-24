package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.PriceImport;
import java.util.List;

/** What became of each file in the inbox. */
record PriceImportResponse(List<File> files) {

    record File(String fileName, int stored, int unchanged, int held, String rejected) {
    }

    static PriceImportResponse of(PriceImport imported) {
        return new PriceImportResponse(imported.files().stream()
                .map(file -> new File(file.fileName(), file.stored(), file.unchanged(), file.held(),
                        file.rejected()))
                .toList());
    }
}
