package com.financeengine.filings.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The companies the owner follows, whatever their listing status. */
public interface Companies {

    /** By name. */
    List<Company> all();

    Optional<Company> company(UUID id);
}
