package com.financeengine.filings.internal.xbrl;

import com.financeengine.filings.internal.statement.Amounts;
import com.financeengine.filings.internal.statement.Hold;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.SheetStatement;
import com.financeengine.filings.internal.statement.StatementChecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One statement of an XBRL file.
 *
 * @param statement its figures have page 0, as an XBRL file has no pages; see {@code sources}
 * @param readHolds what could not be read without guessing
 */
public record XbrlStatement(SheetStatement statement, Map<Item, XbrlSource> sources, List<Hold> readHolds) {

    public XbrlStatement {
        sources = Map.copyOf(sources);
        readHolds = List.copyOf(readHolds);
    }

    /** The holds from reading and from the checks. */
    public List<Hold> holds(ReportingKind kind, Optional<Amounts> previous) {
        List<Hold> holds = new ArrayList<>(readHolds);
        holds.addAll(StatementChecks.check(kind, statement.basis(), statement.amounts(), previous));
        return holds;
    }
}
