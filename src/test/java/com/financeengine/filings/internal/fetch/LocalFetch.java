package com.financeengine.filings.internal.fetch;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.util.unit.DataSize;

/** For tests outside this package: the real fetcher, pointed at a server on this machine. */
public final class LocalFetch implements AutoCloseable {

    private final LocalSite site;
    private final Fetcher fetcher;

    public LocalFetch(Path dataDir, boolean scrapeEnabled) {
        try {
            site = new LocalSite();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        FilingsProperties properties = new FilingsProperties(scrapeEnabled, Duration.ofSeconds(10), 6,
                DataSize.ofMegabytes(80), "", dataDir, "1.2.3");
        fetcher = new Fetcher(properties, Clock.systemUTC(), new Fetcher.Network(
                host -> new InetAddress[] {InetAddress.getByName("93.184.216.34")},
                (url, address) -> new Fetcher.Target(site.route(url), InetAddress.getLoopbackAddress()),
                wait -> { }, Duration.ofSeconds(30)));
    }

    public Fetcher fetcher() {
        return fetcher;
    }

    /** A page at "host/path". */
    public void page(String page, String html) {
        site.serve(page, 200, html.getBytes(StandardCharsets.UTF_8), "Content-Type", "text/html");
    }

    public void file(String page, String content) {
        site.serve(page, 200, content.getBytes(StandardCharsets.UTF_8), "Content-Type", "application/pdf");
    }

    public void status(String page, int status) {
        site.status(page, status);
    }

    /** Host and path of each request received. */
    public List<String> requests() {
        return site.requests();
    }

    @Override
    public void close() {
        site.close();
    }
}
