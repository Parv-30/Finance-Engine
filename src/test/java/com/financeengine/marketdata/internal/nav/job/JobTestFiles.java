package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import com.financeengine.marketdata.internal.nav.store.NavLoad;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.zip.GZIPOutputStream;
import org.springframework.transaction.support.TransactionTemplate;

/** Made-up history files, stored and loaded as a fetch and load step would. */
final class JobTestFiles {

    private static final String HEADER = "Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;"
            + "ISIN Div Reinvestment;Net Asset Value;Date";
    private static final Instant FIRST_FETCH = Instant.parse("2025-02-01T00:00:00Z");

    private final Path cache;
    private final NavLoader loader;
    private final TransactionTemplate transaction;
    private int fetched;

    JobTestFiles(Path cache, NavLoader loader, TransactionTemplate transaction) {
        this.cache = cache;
        this.loader = loader;
        this.transaction = transaction;
    }

    static String row(int scheme, String nav, String date) {
        return scheme + ";Made-up Fund " + scheme + ";;;;;" + nav + ";" + date;
    }

    /** Each file is fetched a minute after the one before. */
    void load(String sha256, String... rows) {
        String text = HEADER + "\n" + String.join("\n", rows) + "\n";
        store(sha256, text);
        var file = new NavFile(sha256, "http://127.0.0.1/" + sha256, sha256 + ".gz", text.length(),
                FIRST_FETCH.plusSeconds(60L * fetched++));
        try {
            NavLoad load = loader.prepare(file, NavParser.parse(NavLayout.HISTORY, new StringReader(text)));
            transaction.executeWithoutResult(status -> load.writes().run());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void store(String sha256, String text) {
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(cache.resolve(sha256 + ".gz")))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
