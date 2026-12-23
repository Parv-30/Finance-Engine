package com.financeengine.filings.internal.fetch;

import static com.financeengine.filings.internal.fetch.FetchException.Kind.LIMIT_REACHED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.NOT_PERMITTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/** Who may be asked for anything at all. */
class FetcherPermitTest extends FetchTestSupport {

    @Test
    void asksNothingWhileScrapingIsSwitchedOff() {
        Fetcher off = fetcher(false, 6, DataSize.ofMegabytes(80), "", Duration.ofSeconds(5));

        assertFails(NOT_PERMITTED, () -> off.start(permit()));
        assertThat(site.requests()).isEmpty();
    }

    @Test
    void refusesASiteWithoutAVerdictThatPermitsFetching() {
        LocalDate accepted = LocalDate.of(2026, 1, 1);

        for (SitePermit refused : List.of(
                permit(null, accepted, SitePermit.State.ACTIVE),
                permit(SitePermit.Verdict.FORBIDDEN, accepted, SitePermit.State.ACTIVE),
                permit(SitePermit.Verdict.UNCLEAR, null, SitePermit.State.ACTIVE),
                permit(SitePermit.Verdict.ALLOWED, null, SitePermit.State.BLOCKED),
                permit(SitePermit.Verdict.UNCLEAR, accepted, SitePermit.State.BLOCKED),
                permit(SitePermit.Verdict.ALLOWED, null, null))) {
            assertFails(NOT_PERMITTED, () -> fetcher().start(refused));
        }
        assertThat(site.requests()).isEmpty();
    }

    @Test
    void fetchesAnAllowedSiteAndAnUnclearOneWhoseRiskWasAccepted() throws Exception {
        site.serve(LISTING, "<html>list</html>");

        fetcher().start(permit()).listingPage();
        fetcher().start(permit(SitePermit.Verdict.UNCLEAR, LocalDate.of(2026, 1, 1), SitePermit.State.ACTIVE))
                .listingPage();

        assertThat(site.requests()).containsExactly(ROBOTS, LISTING, ROBOTS, LISTING);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://investor.example/a.pdf",
        "ftp://investor.example/a.pdf",
        "https://other.example/a.pdf",
        "https://investor.example.other.example/a.pdf",
        "https://user:word@investor.example/a.pdf",
        "https:///a.pdf",
        "/a.pdf",
        "https://investor.example/files/../a.pdf",
        "https://investor.example/files/%2e%2E/a.pdf"
    })
    void getsOnlyOverHttpsFromTheHostsOfTheEntry(String address) throws Exception {
        Fetcher.Run run = fetcher().start(permit());

        assertFails(NOT_PERMITTED, () -> run.document(url(address)));
        assertThat(site.requests()).isEmpty();
    }

    @Test
    void getsDocumentsFromADocumentHost() throws Exception {
        site.serve("static.example/a.pdf", "%PDF-1.7");

        fetcher().start(permit("https://investor.example/reports", "Static.Example"))
                .document(url("https://static.example/a.pdf"));

        assertThat(site.requests()).containsExactly("static.example/robots.txt", "static.example/a.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "nseindia.com", "www.nseindia.com", "NSEINDIA.COM", "archives.nseindia.com.",
        "bseindia.com", "api.bseindia.com"
    })
    void refusesExchangeHostsWhateverTheEntrySays(String host) throws Exception {
        assertFails(NOT_PERMITTED, () -> fetcher().start(permit("https://" + host + "/reports")));

        Fetcher.Run run = fetcher().start(permit("https://investor.example/reports", host));
        assertFails(NOT_PERMITTED, () -> run.document(url("https://" + host + "/a.pdf")));

        assertThat(site.requests()).isEmpty();
        assertThat(lookups).isEmpty();
    }

    @Test
    void doesNotFollowARedirectToAnExchange() throws Exception {
        site.redirect("investor.example/a.pdf", "https://www.bseindia.com/a.pdf");
        Fetcher.Run run = fetcher().start(permit("https://investor.example/reports", "www.bseindia.com"));

        assertFails(NOT_PERMITTED, () -> run.document(url("https://investor.example/a.pdf")));

        assertThat(site.requests()).containsExactly(ROBOTS, "investor.example/a.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "127.0.0.1", "127.8.8.8", "0.0.0.0", "0.1.2.3", "10.0.0.1", "172.16.0.1", "172.31.255.255",
        "192.168.1.1", "169.254.169.254", "100.64.0.1", "224.0.0.1", "255.255.255.255",
        "::1", "::", "fe80::1", "fc00::1", "fd12::1", "fec0::1", "ff02::1", "::ffff:127.0.0.1",
        "64:ff9b::7f00:1", "2002:7f00:1::1"
    })
    void refusesANameThatResolvesToAnAddressThatIsNotPublic(String address) throws Exception {
        addresses.put("investor.example", List.of("93.184.216.34", address));
        Fetcher.Run run = fetcher().start(permit());

        assertFails(NOT_PERMITTED, run::listingPage);
        assertThat(site.requests()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"172.32.0.1", "100.128.0.1", "2606:2800:220:1::1"})
    void acceptsPublicAddresses(String address) throws Exception {
        addresses.put("investor.example", List.of(address));
        site.serve(LISTING, "list");

        fetcher().start(permit()).listingPage();

        assertThat(site.requests()).containsExactly(ROBOTS, LISTING);
    }

    @Test
    void connectsToTheAddressThatWasChecked() throws Exception {
        addresses.put("investor.example", List.of("93.184.216.99"));
        site.serve(LISTING, "list");

        fetcher().start(permit()).listingPage();

        assertThat(connected).containsExactly("93.184.216.99", "93.184.216.99");
        assertThat(lookups).containsExactly("investor.example", "investor.example");
    }

    // The fetcher the application uses; these names are answered without a look up elsewhere.
    @ParameterizedTest
    @ValueSource(strings = {"localhost", "127.0.0.1", "[::1]", "192.168.0.1", "169.254.169.254"})
    void theApplicationsFetcherRefusesThisComputerAndTheLocalNetwork(String host) throws Exception {
        Fetcher real = new Fetcher(new FilingsProperties(true, GAP, 6, DataSize.ofMegabytes(80), "", dataDir,
                "1.2.3"), aMinuteLaterAtEveryLook());
        Fetcher.Run run = real.start(permit("https://" + host + "/reports"));
        URI ignored = url("https://" + host + "/reports");

        assertFails(NOT_PERMITTED, () -> run.document(ignored));
    }

    // So that the real fetcher finds its gap already over.
    private static Clock aMinuteLaterAtEveryLook() {
        AtomicInteger minutes = new AtomicInteger();
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(call -> Instant.EPOCH.plus(Duration.ofMinutes(minutes.incrementAndGet())));
        return clock;
    }

    @Test
    void followsARedirectWithinTheHostsOfTheEntry() throws Exception {
        site.redirect("investor.example/a.pdf", "https://static.example/b.pdf");
        site.serve("static.example/b.pdf", "%PDF-1.7");

        Download download = fetcher().start(permit("https://investor.example/reports", "static.example"))
                .document(url("https://investor.example/a.pdf"));

        assertThat(download.url()).isEqualTo(url("https://static.example/b.pdf"));
        assertThat(site.requests()).containsExactly(ROBOTS, "investor.example/a.pdf",
                "static.example/robots.txt", "static.example/b.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://elsewhere.example/b.pdf", "http://investor.example/b.pdf"})
    void doesNotFollowARedirectOutOfThem(String target) throws Exception {
        site.redirect("investor.example/a.pdf", target);
        Fetcher.Run run = fetcher().start(permit());

        assertFails(NOT_PERMITTED, () -> run.document(url("https://investor.example/a.pdf")));
        assertThat(site.requests()).containsExactly(ROBOTS, "investor.example/a.pdf");
    }

    @Test
    void stopsARedirectLoopAtTheRequestLimit() throws Exception {
        site.redirect("investor.example/a.pdf", "/a.pdf");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(LIMIT_REACHED, () -> run.document(url("https://investor.example/a.pdf")));
        assertThat(site.requests()).hasSize(6);
    }
}
