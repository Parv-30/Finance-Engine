package com.financeengine.filings.internal.statement;

import java.util.List;

/** The whole file is refused. The problems name lines and fields, never the file's own text. */
public class SheetRejectedException extends RuntimeException {

    private final transient List<String> problems;

    SheetRejectedException(List<String> problems) {
        super(String.join("; ", problems));
        this.problems = List.copyOf(problems);
    }

    SheetRejectedException(String problem) {
        this(List.of(problem));
    }

    public List<String> problems() {
        return problems;
    }
}
