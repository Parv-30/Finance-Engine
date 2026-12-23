package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/** A company with every ISIN it has had, oldest first. */
public record Company(UUID id, String name, Industry industry, ListingStatus status, List<String> isins) {
}
