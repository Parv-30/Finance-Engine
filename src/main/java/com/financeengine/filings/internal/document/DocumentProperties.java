package com.financeengine.filings.internal.document;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/** The two settings the fetcher also reads; its own record checks the values. */
@ConfigurationProperties("finance.filings")
record DocumentProperties(
        @DefaultValue("data/filings") Path dataDir,
        @DefaultValue("80MB") DataSize maxBytes) {
}
