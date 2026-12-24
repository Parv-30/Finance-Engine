package com.financeengine.filings.internal.fetch;

import static com.financeengine.filings.internal.fetch.FetchException.Kind.FAILED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.LIMIT_REACHED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/** What is sent, how often, and what becomes of the answer. */
class FetcherTransferTest extends FetchTestSupport {

    private static final String PDF = "investor.example/a.pdf";
    private static final String PDF_URL = "https://investor.example/a.pdf";

    @Test
    void saysWhatItIsAndSendsNothingElseAboutAnyone() throws Exception {
        site.serve(LISTING, 200, "list".getBytes(), "Set-Cookie", "session=1");
        site.serve(PDF, "%PDF-1.7");
        Fetcher.Run run = fetcher().start(permit());

        run.listingPage();
        run.document(url(PDF_URL));

        assertThat(site.headers()).hasSize(3).allSatisfy(sent -> {
            assertThat(sent.get("User-agent")).containsExactly("finance-engine/1.2.3 (automated; personal research)");
            assertThat(sent.keySet()).extracting(name -> name.toLowerCase(Locale.ROOT))
                    .doesNotContain("cookie", "referer", "authorization", "proxy-authorization", "from");
        });
    }

    @Test
    void addsContactDetailsOnlyWhenTheOwnerSetsThem() throws Exception {
        site.serve(LISTING, "list");

        fetcher(true, 6, DataSize.ofMegabytes(80), "owner@mail.example", Duration.ofSeconds(5))
                .start(permit()).listingPage();

        assertThat(site.headers().getFirst().getFirst("User-agent"))
                .isEqualTo("finance-engine/1.2.3 (automated; personal research; owner@mail.example)");
    }

    @Test
    void leavesTheGapBeforeEveryRequestAlsoBetweenRuns() throws Exception {
        site.serve(LISTING, "list");
        Fetcher fetcher = fetcher();

        fetcher.start(permit()).listingPage();
        fetcher.start(permit()).listingPage();

        // The first wait follows a start of the application, which forgets the last request.
        assertThat(waits).containsExactly(GAP, GAP, GAP, GAP);
    }

    @Test
    void makesOneRequestAtATimeHoweverManyRunsThereAre() throws Exception {
        AtomicInteger open = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        site.on(LISTING, exchange -> {
            most.accumulateAndGet(open.incrementAndGet(), Math::max);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            open.decrementAndGet();
            exchange.sendResponseHeaders(200, -1);
        });
        Fetcher fetcher = fetcher();

        try (ExecutorService threads = Executors.newFixedThreadPool(3)) {
            List<Future<Download>> runs = threads.invokeAll(Collections.nCopies(3,
                    () -> fetcher.start(permit()).listingPage()));
            for (Future<Download> run : runs) {
                run.get();
            }
        }

        assertThat(most).hasValue(1);
    }

    @Test
    void makesNoMoreThanSixRequestsInARunCountingRobots() throws Exception {
        for (int i = 1; i <= 6; i++) {
            site.serve("investor.example/" + i + ".pdf", "%PDF-1.7");
        }
        Fetcher.Run run = fetcher().start(permit());
        for (int i = 1; i <= 5; i++) {
            run.document(url("https://investor.example/" + i + ".pdf"));
        }

        assertFails(LIMIT_REACHED, () -> run.document(url("https://investor.example/6.pdf")));
        assertThat(site.requests()).hasSize(6);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 503})
    void stopsAtARefusalWithoutTryingAgain(int status) throws Exception {
        site.serve(PDF, status, new byte[0], "Retry-After", "0");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(REFUSED, () -> run.document(url(PDF_URL)));
        assertFails(REFUSED, run::listingPage);
        assertThat(site.requests()).containsExactly(ROBOTS, PDF);
        assertThat(filesKept()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "text/html; charset=utf-8|%PDF-1.7",
        "application/pdf|  <!DOCTYPE html><title>Blocked</title>",
        "application/octet-stream|<HTML><body>Are you human?</body></HTML>",
        "text/xml|<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"/>",
        "application/pdf|<!-- challenge --><html></html>"
    })
    void takesAWebPageWhereADocumentWasExpectedAsARefusal(String typeAndBody) throws Exception {
        String[] parts = typeAndBody.split("\\|", 2);
        site.serve(PDF, 200, parts[1].getBytes(StandardCharsets.UTF_8), "Content-Type", parts[0]);
        Fetcher.Run run = fetcher().start(permit());

        assertFails(REFUSED, () -> run.document(url(PDF_URL)));
        assertThat(filesKept()).isEmpty();
    }

    @Test
    void knowsAPageByItsTypeEvenWhenItsBodyCannotBeRead() throws Exception {
        site.on(PDF, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write('<');
        });
        Fetcher.Run run = fetcher().start(permit());

        assertFails(REFUSED, () -> run.document(url(PDF_URL)));
    }

    @Test
    void keepsAnXmlDocumentAndAListingPage() throws Exception {
        site.serve(LISTING, 200, "<html></html>".getBytes(), "Content-Type", "text/html");
        site.serve("investor.example/a.xml", "<?xml version=\"1.0\"?><xbrl/>");
        Fetcher.Run run = fetcher().start(permit());

        assertThat(run.listingPage().file()).hasContent("<html></html>");
        assertThat(run.document(url("https://investor.example/a.xml")).bytes()).isEqualTo(28);
    }

    @ParameterizedTest
    @ValueSource(ints = {204, 206, 404, 500})
    void failsOnAnyOtherAnswerWithoutCallingItARefusal(int status) throws Exception {
        site.status(PDF, status);
        site.serve(LISTING, "list");
        Fetcher.Run run = fetcher().start(permit());

        assertFails(FAILED, () -> run.document(url(PDF_URL)));
        run.listingPage();

        assertThat(filesKept()).hasSize(1);
    }

    @Test
    void givesTheFileItsSizeAndItsHash() throws Exception {
        site.serve(PDF, "%PDF-1.7 made up");

        Download download = fetcher().start(permit()).document(url(PDF_URL));

        assertThat(download.file()).hasParentRaw(dataDir).hasContent("%PDF-1.7 made up");
        assertThat(download.bytes()).isEqualTo(16);
        assertThat(download.sha256()).isEqualTo(sha256("%PDF-1.7 made up".getBytes()));
    }

    @Test
    void unpacksACompressedDocument() throws Exception {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(packed)) {
            gzip.write("%PDF-1.7".getBytes());
        }
        site.serve(PDF, 200, packed.toByteArray(), "Content-Encoding", "gzip");

        assertThat(fetcher().start(permit()).document(url(PDF_URL)).file()).hasContent("%PDF-1.7");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsNothingOfABodyOverTheCap(boolean lengthSaid) throws Exception {
        site.on(PDF, exchange -> {
            exchange.sendResponseHeaders(200, lengthSaid ? 2_000 : 0);
            exchange.getResponseBody().write(new byte[2_000]);
        });
        Fetcher.Run run = fetcher(true, 6, DataSize.ofBytes(1_999), "", Duration.ofSeconds(5)).start(permit());

        assertFails(FAILED, () -> run.document(url(PDF_URL)));
        assertThat(filesKept()).isEmpty();
    }

    @Test
    void writesAThirtyMegabyteBodyToDiskWhileItArrives() throws Exception {
        byte[] block = new byte[1 << 20];
        MessageDigest sent = MessageDigest.getInstance("SHA-256");
        AtomicBoolean onDiskBeforeTheEnd = new AtomicBoolean();
        site.on(PDF, exchange -> {
            exchange.sendResponseHeaders(200, 30L * block.length);
            OutputStream body = exchange.getResponseBody();
            for (int i = 0; i < 30; i++) {
                if (i == 29) {
                    onDiskBeforeTheEnd.set(waitForBytesOnDisk(20L * block.length));
                }
                block[0] = (byte) i;
                sent.update(block);
                body.write(block);
                body.flush();
            }
            site.keepOpen(exchange);
        });

        Download download = fetcher().start(permit()).document(url(PDF_URL));

        assertThat(onDiskBeforeTheEnd).isTrue();
        assertThat(download.bytes()).isEqualTo(30L << 20);
        assertThat(Files.size(download.file())).isEqualTo(30L << 20);
        assertThat(download.sha256()).isEqualTo(HexFormat.of().formatHex(sent.digest()));
    }

    @Test
    void givesUpOnABodyThatStops() throws Exception {
        site.on(PDF, exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(new byte[10]);
            exchange.getResponseBody().flush();
            try {
                Thread.sleep(Duration.ofSeconds(30));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Fetcher.Run run = fetcher(true, 6, DataSize.ofMegabytes(1), "", Duration.ofSeconds(1)).start(permit());

        assertFails(FAILED, () -> run.document(url(PDF_URL)));
        assertThat(filesKept()).isEmpty();
    }

    @Test
    void saysAFixedReasonWhenTheDownloadCannotBeSavedHere() throws Exception {
        site.serve(PDF, "%PDF-1.7");
        // A file where the folder should be: creating the folder fails with the path as its message.
        dataDir = Files.createFile(dataDir.resolve("in-the-way"));
        Fetcher.Run run = fetcher().start(permit());

        FetchException failure = assertFails(FAILED, () -> run.document(url(PDF_URL)));

        assertThat(failure).hasMessage("Could not save the download on this computer: " + PDF_URL).hasNoCause();
    }

    private boolean waitForBytesOnDisk(long wanted) {
        for (int i = 0; i < 1_000; i++) {
            if (filesKept().stream().mapToLong(file -> file.toFile().length()).sum() >= wanted) {
                return true;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private List<Path> filesKept() {
        try (Stream<Path> files = Files.list(dataDir)) {
            return files.toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
