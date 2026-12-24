package com.financeengine.filings.api;

import java.util.List;

public record ReadDetail(ReadRecord read, List<ReadLine> lines) {
}
