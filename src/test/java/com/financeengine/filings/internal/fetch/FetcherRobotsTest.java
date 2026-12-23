package com.financeengine.filings.internal.fetch;

import static com.financeengine.filings.internal.fetch.FetchException.Kind.DISALLOWED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.FAILED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.NOT_PERMITTED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FetcherRobotsTest extends FetchTestSupport {

    private static final String PDF = "investor.example/a.pdf";
    private static final String PDF_URL = "https://investor.example/a.pdf";

    @Test
    void readsRobotsOnceInARunAndAgainInTheNext() throws Exception {
        site.serve(LISTING, "list");
        site.serve(PDF, "%PDF-1.7");
        Fetcher fetcher = fetcher();

        Fetcher.Run run = fetcher.start(permit());
        run.listingPage();
        run.document(url(PDF_URL));
        fetcher.start(permit()).listingPage();

        assertThat(site.requests()).containsExactly(ROBOTS, LISTING, PDF, ROBOTS, LISTING);
    }

    @Test
    void asksNothingThatRobotsForbids() throws Exception {
        site.serve(ROBOTS, "User-agent: *\nDisallow: /*.pdf$\n");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(DISALLOWED, () -> run.document(url(PDF_URL)));
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @Test
    void checksTheRobotsOfTheHostARedirectLeadsTo() throws Exception {
        site.redirect(PDF, "https://static.example/b.pdf");
        site.serve("static.example/robots.txt", "User-agent: *\nDisallow: /\n");
        Fetcher.Run run = fetcher().start(permit("https://investor.example/reports", "static.example"));

        assertFails(DISALLOWED, () -> run.document(url(PDF_URL)));
        assertThat(site.requests()).containsExactly(ROBOTS, PDF, "static.example/robots.txt");
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 503})
    void takesARefusalOfRobotsAsARefusalOfTheSite(int status) throws Exception {
        site.status(ROBOTS, status);
        Fetcher.Run run = fetcher().start(permit());

        assertFails(REFUSED, run::listingPage);
        assertFails(REFUSED, () -> run.document(url(PDF_URL)));
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @ParameterizedTest
    @ValueSource(ints = {204, 301, 400, 410, 500, 502})
    void fetchesNothingFromAHostWhoseRobotsCannotBeRead(int status) throws Exception {
        site.status(ROBOTS, status);
        Fetcher.Run run = fetcher().start(permit());

        assertFails(FAILED, run::listingPage);
        assertFails(FAILED, () -> run.document(url(PDF_URL)));
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @Test
    void doesNotTryADroppedConnectionAgain() throws Exception {
        site.on(ROBOTS, exchange -> {
            throw new IOException("dropped");
        });
        Fetcher.Run run = fetcher().start(permit());

        assertFails(FAILED, run::listingPage);
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @Test
    void takesAWebPageInPlaceOfRobotsAsARefusal() throws Exception {
        site.serve(ROBOTS, "\n <!DOCTYPE html><html>Checking your browser</html>");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(REFUSED, run::listingPage);
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @Test
    void doesNotCutShortAVeryLargeRobots() throws Exception {
        site.serve(ROBOTS, "User-agent: *\n" + "# filler\n".repeat(70_000) + "Disallow: /\n");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(FAILED, run::listingPage);
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void readsACompressedRobots(boolean saidToBe) throws Exception {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(packed)) {
            gzip.write("User-agent: *\nDisallow: /\n".getBytes(StandardCharsets.UTF_8));
        }
        String[] headers = saidToBe ? new String[] {"Content-Encoding", "gzip"} : new String[0];
        site.serve(ROBOTS, 200, packed.toByteArray(), headers);
        Fetcher.Run run = fetcher().start(permit());

        assertFails(DISALLOWED, run::listingPage);
    }

    @Test
    void doesNotGuessAtAnEncodingItCannotRead() throws Exception {
        site.serve(ROBOTS, 200, new byte[] {1, 2, 3}, "Content-Encoding", "br");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(FAILED, run::listingPage);
    }

    @Test
    void doesNotFollowARedirectOfRobotsOutOfTheHostsOfTheEntry() throws Exception {
        site.redirect(ROBOTS, "https://elsewhere.example/robots.txt");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(NOT_PERMITTED, run::listingPage);
        assertThat(site.requests()).containsExactly(ROBOTS);
    }

    @Test
    void followsARedirectOfRobotsWithinThem() throws Exception {
        site.redirect(ROBOTS, "https://static.example/robots.txt");
        site.serve("static.example/robots.txt", "User-agent: *\nDisallow: /reports\n");
        Fetcher.Run run = fetcher().start(permit("https://investor.example/reports", "static.example"));

        assertFails(DISALLOWED, run::listingPage);
    }

    @Test
    void waitsTheCrawlDelayBetweenRequestsAlsoInTheNextRun() throws Exception {
        site.serve(ROBOTS, "User-agent: *\nCrawl-delay: 45\n");
        site.serve(LISTING, "list");
        Fetcher fetcher = fetcher();
        fetcher.start(permit()).listingPage();
        waits.clear();

        fetcher.start(permit()).listingPage();

        assertThat(waits).containsExactly(Duration.ofSeconds(45), Duration.ofSeconds(45));
    }

    @Test
    void neverSleepsLongerThanAMinuteForACrawlDelayItRefused() throws Exception {
        site.serve(ROBOTS, "User-agent: *\nCrawl-delay: 86400\n");
        Fetcher fetcher = fetcher();
        assertFails(NOT_PERMITTED, fetcher.start(permit())::listingPage);
        waits.clear();

        assertFails(NOT_PERMITTED, fetcher.start(permit())::listingPage);

        assertThat(waits).containsExactly(Duration.ofSeconds(60));
    }

    @Test
    void stopsTheRunForACrawlDelayOverAMinute() throws Exception {
        site.serve(ROBOTS, "User-agent: *\nCrawl-delay: 61\n");
        Fetcher.Run run = fetcher().start(permit("https://investor.example/reports", "static.example"));

        assertFails(NOT_PERMITTED, run::listingPage);
        assertFails(NOT_PERMITTED, () -> run.document(url("https://static.example/a.pdf")));
        assertThat(site.requests()).containsExactly(ROBOTS);
    }
}
