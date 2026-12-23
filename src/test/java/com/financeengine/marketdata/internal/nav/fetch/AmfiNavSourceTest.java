package com.financeengine.marketdata.internal.nav.fetch;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class AmfiNavSourceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T06:00:00Z");
    private static final Duration DEADLINE = Duration.ofSeconds(10);
    private static final Duration SHORT_DEADLINE = Duration.ofMillis(500);
    private static final long MAX_BYTES = 100_000;

    @TempDir
    private Path temp;
    private Path cache;
    private LocalPublisher publisher;

    @BeforeEach
    void startPublisher() throws IOException {
        cache = temp.resolve("data").resolve("nav");
        publisher = new LocalPublisher();
    }

    @AfterEach
    void stopPublisher() {
        publisher.close();
    }

    @Test
    void storesTheLatestFileCompressedAndNamedByItsHash() throws Exception {
        byte[] body = sample("latest-nav-sample.txt");
        publisher.serve("/latest", 200, body);

        NavFile file = source().fetchLatest();

        assertThat(file).isEqualTo(new NavFile(sha256(body), publisher.url("/latest").toString(),
                sha256(body) + ".gz", body.length, NOW));
        assertThat(cached()).containsExactly(file.path());
        assertThat(gunzip(cache.resolve(file.path()))).isEqualTo(body);
    }

    @Test
    void asksForTheHistoryOfTheGivenDates() throws Exception {
        publisher.serve("/history", 200, sample("history-nav-sample.txt"));

        NavFile file = source().fetchHistory(LocalDate.of(2026, 9, 5), LocalDate.of(2026, 10, 4));

        assertThat(publisher.requests()).containsExactly("/history?frmdt=05-Sep-2026&todt=04-Oct-2026");
        assertThat(file.url()).isEqualTo(publisher.url("/history?frmdt=05-Sep-2026&todt=04-Oct-2026").toString());
    }

    @Test
    void readsTheStoredFileInEachLayout() throws Exception {
        publisher.serve("/latest", 200, sample("latest-nav-sample.txt"));
        publisher.serve("/history", 200, sample("history-nav-sample.txt"));
        AmfiNavSource source = source();
        NavFile latest = source.fetchLatest();
        NavFile history = source.fetchHistory(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 23));

        ParsedNavFile latestRows = source.read(NavLayout.LATEST, latest.path());
        ParsedNavFile historyRows = source.read(NavLayout.HISTORY, history.path());

        assertThat(latestRows.layout()).isEqualTo(NavLayout.LATEST);
        assertThat(latestRows.rows()).isNotEmpty();
        assertThat(historyRows.layout()).isEqualTo(NavLayout.HISTORY);
        assertThat(historyRows.rows()).isNotEmpty();
    }

    @Test
    void failsForGoodWhenTheStoredFileIsGone() {
        assertThatThrownBy(() -> source().read(NavLayout.LATEST, "absent.gz"))
                .isInstanceOf(PermanentStepException.class);
    }

    @Test
    void storesTheSameContentOnce() throws Exception {
        publisher.serve("/latest", 200, "same".getBytes(UTF_8));

        NavFile first = source().fetchLatest();
        NavFile second = source().fetchLatest();

        assertThat(second.path()).isEqualTo(first.path());
        assertThat(cached()).containsExactly(first.path());
    }

    @Test
    void followsARedirect() throws Exception {
        publisher.redirect("/latest", publisher.url("/moved").toString());
        publisher.serve("/moved", 200, "moved here".getBytes(UTF_8));

        NavFile file = source().fetchLatest();

        assertThat(gunzip(cache.resolve(file.path()))).asString(UTF_8).isEqualTo("moved here");
        assertThat(publisher.requests()).containsExactly("/latest", "/moved");
    }

    @Test
    void failsOnAStatusOtherThan200() {
        for (int status : List.of(203, 204, 404, 500)) {
            try (LocalPublisher failing = publisherAnswering(status)) {
                assertThatThrownBy(() -> source(failing.url("/latest"), DEADLINE).fetchLatest())
                        .isInstanceOf(IOException.class)
                        .hasMessageContaining("status " + status)
                        .isInstanceOfSatisfying(HttpStatusException.class,
                                refused -> assertThat(refused.status()).isEqualTo(status));
            }
        }
        assertThat(cached()).isEmpty();
    }

    @Test
    void acceptsAFileOfExactlyTheLargestSize() throws Exception {
        publisher.serve("/latest", 200, new byte[(int) MAX_BYTES]);

        assertThat(source().fetchLatest().sizeBytes()).isEqualTo(MAX_BYTES);
    }

    @Test
    void failsOnAnOversizeResponse() {
        publisher.serve("/latest", 200, new byte[(int) MAX_BYTES + 1]);

        assertThatThrownBy(() -> source().fetchLatest())
                .isInstanceOf(IOException.class)
                .hasMessageContaining("larger than");
        assertThat(cached()).isEmpty();
    }

    @Test
    void failsOnAnOversizeResponseThatGivesNoLength() {
        publisher.serveWithoutLength("/latest", new byte[(int) MAX_BYTES * 20]);

        assertThatThrownBy(() -> source().fetchLatest())
                .isInstanceOf(IOException.class)
                .hasMessageContaining("larger than");
        assertThat(cached()).isEmpty();
    }

    @Test
    void failsWhenNoAnswerComesInTime() {
        publisher.stallBeforeAnswering("/latest");

        assertThatThrownBy(() -> source(publisher.url("/latest"), SHORT_DEADLINE).fetchLatest())
                .isInstanceOf(IOException.class)
                .hasMessageContaining("not finished within");
        assertThat(cached()).isEmpty();
    }

    @Test
    void failsWhenTheBodyStalls() {
        publisher.stallMidBody("/latest", "half a file".getBytes(UTF_8));

        assertThatThrownBy(() -> source(publisher.url("/latest"), SHORT_DEADLINE).fetchLatest())
                .isInstanceOf(IOException.class)
                .hasMessageContaining("not finished within");
        assertThat(cached()).isEmpty();
    }

    @Test
    void isOnlineWhenTheSourcesPortAcceptsAndSendsNothing() throws Exception {
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(5_000);

            assertThat(source(urlOf(listener), DEADLINE).isOnline()).isTrue();

            try (Socket accepted = listener.accept()) {
                accepted.setSoTimeout(5_000);
                assertThat(accepted.getInputStream().readAllBytes()).isEmpty();
            }
        }
        assertThat(cached()).isEmpty();
    }

    @Test
    void isOfflineWhenTheSourcesPortIsClosed() throws Exception {
        URI closed;
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = urlOf(listener);
        }

        assertThat(source(closed, DEADLINE).isOnline()).isFalse();
    }

    @Test
    void theHistoryHostIsAskedSeparately() throws Exception {
        URI closed;
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = urlOf(listener);
        }

        AmfiNavSource source = source(closed, DEADLINE);

        assertThat(source.isHistoryOnline()).isTrue();
        assertThat(source.isOnline()).isFalse();
        assertThat(publisher.requests()).isEmpty();
    }

    @Test
    void theHistoryForABackfillIsNotRedirected() throws Exception {
        publisher.redirect("/history", "/elsewhere");
        publisher.serve("/elsewhere", 200, new byte[] {1});

        assertThatThrownBy(() -> source().fetchPastRange(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-01-31")))
                .isInstanceOfSatisfying(HttpStatusException.class,
                        answer -> assertThat(answer.status()).isEqualTo(302));
        assertThat(publisher.requests()).hasSize(1);
        assertThat(cached()).isEmpty();
    }

    private static URI urlOf(ServerSocket listener) {
        return URI.create("http://" + listener.getInetAddress().getHostAddress() + ":"
                + listener.getLocalPort() + "/latest");
    }

    private static LocalPublisher publisherAnswering(int status) {
        try {
            LocalPublisher failing = new LocalPublisher();
            failing.serve("/latest", status, new byte[0]);
            return failing;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private AmfiNavSource source() {
        return source(publisher.url("/latest"), DEADLINE);
    }

    private AmfiNavSource source(URI latestUrl, Duration deadline) {
        AmfiSettings settings =
                new AmfiSettings(latestUrl, publisher.url("/history"), cache, MAX_BYTES, deadline);
        return new AmfiNavSource(settings, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private List<String> cached() {
        if (!Files.exists(cache)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(cache)) {
            return files.map(file -> file.getFileName().toString()).toList();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private byte[] sample(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/marketdata/nav/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] gunzip(Path file) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            return in.readAllBytes();
        }
    }

    private static String sha256(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
