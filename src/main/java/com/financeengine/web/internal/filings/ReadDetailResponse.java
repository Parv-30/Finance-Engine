package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReadDetail;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadSection;
import java.math.BigDecimal;
import java.util.List;

/**
 * A read with its printed lines: those a label matched, and the rows with figures that none did.
 * Decimals are strings.
 */
record ReadDetailResponse(ReadResponse read, List<Line> lines, List<Line> unmatched) {

    record Line(Item item, ReadSection section, int page, String text, String currentToken, String previousToken,
            String value, String unitScale, String problem) {

        static Line of(ReadLine line) {
            return new Line(line.item(), line.section(), line.page(), line.text(), line.currentToken(),
                    line.previousToken(), plain(line.value()), plain(line.unitScale()), line.problem());
        }

        private static String plain(BigDecimal value) {
            return value == null ? null : value.toPlainString();
        }
    }

    static ReadDetailResponse of(ReadDetail detail) {
        return new ReadDetailResponse(ReadResponse.of(detail.read()),
                detail.lines().stream().filter(line -> line.item() != null).map(Line::of).toList(),
                detail.lines().stream().filter(line -> line.item() == null).map(Line::of).toList());
    }
}
