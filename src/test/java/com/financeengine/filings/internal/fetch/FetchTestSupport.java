package com.financeengine.filings.internal.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

/** A fetcher whose sites are a local server, whose names resolve as told and whose waits are instant. */
abstract class FetchTestSupport {

    static final String LISTING = "investor.example/reports";
    static final String ROBOTS = "investor.example/robots.txt";
    static final Duration GAP = Duration.ofSeconds(10);

    @TempDir
    Path dataDir;

    LocalSite site;
    final List<Duration> waits = new ArrayList<>();
    final List<String> lookups = new ArrayList<>();
    final List<String> connected = new ArrayList<>();
    final Map<String, List<String>> addresses = new HashMap<>();
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");

    @BeforeEach
    void startSite() throws IOException {
        site = new LocalSite();
    }

    @AfterEach
    void stopSite() {
        site.close();
    }

    Fetcher fetcher() {
        return fetcher(true, 6, DataSize.ofMegabytes(80), "", Duration.ofSeconds(30));
    }

    Fetcher fetcher(boolean enabled, int maxRequests, DataSize maxBytes, String contact, Duration deadline) {
        FilingsProperties properties =
                new FilingsProperties(enabled, GAP, maxRequests, maxBytes, contact, dataDir, "1.2.3");
        return new Fetcher(properties, clock(), new Fetcher.Network(this::resolve, (url, address) -> {
            connected.add(address.getHostAddress());
            return new Fetcher.Target(site.route(url), InetAddress.getLoopbackAddress());
        }, wait -> {
            waits.add(wait);
            now = now.plus(wait);
        }, deadline));
    }

    private InetAddress[] resolve(String host) throws UnknownHostException {
        lookups.add(host);
        List<String> found = addresses.getOrDefault(host, List.of("93.184.216.34"));
        InetAddress[] resolved = new InetAddress[found.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = InetAddress.getByName(found.get(i));
        }
        return resolved;
    }

    private Clock clock() {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
    }

    static SitePermit permit(String listingUrl, String... documentHosts) {
        return new SitePermit(URI.create(listingUrl), Set.of(documentHosts), SitePermit.Verdict.ALLOWED, null,
                SitePermit.State.ACTIVE);
    }

    static SitePermit permit() {
        return permit("https://investor.example/reports");
    }

    static SitePermit permit(SitePermit.Verdict verdict, LocalDate riskAcceptedOn, SitePermit.State state) {
        return new SitePermit(URI.create("https://investor.example/reports"), Set.of(), verdict, riskAcceptedOn,
                state);
    }

    static URI url(String address) {
        return URI.create(address);
    }

    static FetchException assertFails(FetchException.Kind kind, ThrowingCallable call) {
        FetchException failure = catchThrowableOfType(FetchException.class, call);
        assertThat(failure).as("a %s failure", kind).isNotNull();
        assertThat(failure.kind()).as(failure.getMessage()).isEqualTo(kind);
        return failure;
    }
}
