package com.financeengine.filings.internal.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What goes over the wire, against servers on this machine. */
class TransportTest {

    private static final InetAddress HERE = InetAddress.getLoopbackAddress();
    private static final char[] PASSWORD = "test-only".toCharArray();

    private static SSLContext tls;

    private final Transport transport = transport((SSLSocketFactory) SSLSocketFactory.getDefault());

    private static Transport transport(SSLSocketFactory factory) {
        return new Transport("agent/1", Duration.ofSeconds(10), factory);
    }

    // A certificate for good.example, made for this test run and trusted only by it.
    @BeforeAll
    static void makeACertificate(@TempDir Path dir) throws Exception {
        Path store = dir.resolve("server.p12");
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-keyalg", "EC", "-dname", "CN=good.example", "-ext", "SAN=dns:good.example",
                "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", String.valueOf(PASSWORD))
                .inheritIO().start();
        assertThat(keytool.waitFor()).isZero();
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, PASSWORD);
        }
        KeyManagerFactory ours = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        ours.init(keys, PASSWORD);
        TrustManagerFactory trusted = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        KeyStore certificates = KeyStore.getInstance("PKCS12");
        certificates.load(null, null);
        certificates.setCertificateEntry("good", keys.getCertificate(keys.aliases().nextElement()));
        trusted.init(certificates);
        tls = SSLContext.getInstance("TLS");
        tls.init(ours.getKeyManagers(), trusted.getTrustManagers(), null);
    }

    @Test
    void talksToAServerWhoseCertificateNamesTheHostAtTheGivenAddress() throws Exception {
        try (TlsServer server = new TlsServer()) {
            String body = transport(scrambling(tls.getSocketFactory())).get(server.url("good.example"), HERE,
                    (status, headers, in) -> status + " " + new String(in.readAllBytes()));

            assertThat(body).isEqualTo("200 secret");
            assertThat(server.requested.join()).isEqualTo("GET / HTTP/1.1");
        }
    }

    @Test
    void refusesACertificateForAnotherName() throws Exception {
        try (TlsServer server = new TlsServer()) {
            assertThatThrownBy(() -> transport(scrambling(tls.getSocketFactory()))
                    .get(server.url("other.example"), HERE, (status, headers, in) -> status))
                    .isInstanceOf(SSLException.class)
                    .hasMessageContaining("other.example");
        }
    }

    @Test
    void refusesACertificateThatIsNotTrusted() throws Exception {
        try (TlsServer server = new TlsServer()) {
            assertThatThrownBy(() -> transport(scrambling((SSLSocketFactory) SSLSocketFactory.getDefault()))
                    .get(server.url("good.example"), HERE, (status, headers, in) -> status))
                    .isInstanceOf(SSLException.class)
                    .hasMessageContaining("certification path");
        }
    }

    @Test
    void sendsOnePlainRequest() throws Exception {
        try (CannedServer server = new CannedServer("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok")) {
            URI url = server.url("/a%20b/caf\u00e9?q=1#part");

            transport.get(url, HERE, (status, headers, in) -> in.readAllBytes());

            assertThat(server.received.join()).containsExactly("GET /a%20b/caf%C3%A9?q=1 HTTP/1.1",
                    "Host: investor.example:" + url.getPort(), "User-Agent: agent/1", "Accept: */*",
                    "Connection: close");
        }
    }

    @Test
    void readsAChunkedBodyAfterAnInterimAnswer() throws Exception {
        String answer = "HTTP/1.1 103 Early Hints\r\nLink: </a>\r\n\r\nHTTP/1.1 200 OK\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n3;x=y\r\nabc\r\nA\r\ndefghijklm\r\n0\r\nT: 1\r\n\r\n";
        try (CannedServer server = new CannedServer(answer)) {
            assertThat(body(server)).isEqualTo("abcdefghijklm");
        }
    }

    @Test
    void readsABodyThatEndsWithTheConnection() throws Exception {
        try (CannedServer server = new CannedServer("HTTP/1.0 200 OK\r\n\r\nall of it")) {
            assertThat(body(server)).isEqualTo("all of it");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "garbage\r\n\r\n",
        "HTTP/1.1 200 OK\r\n : nameless\r\n\r\n",
        "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nab",
        "HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\nab",
        "HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\nabc\r\n0\r\n\r\n",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: compress\r\n\r\nab"
    })
    void failsOnAnAnswerThatIsBrokenOrCutShort(String answer) throws Exception {
        try (CannedServer server = new CannedServer(answer)) {
            assertThatThrownBy(() -> body(server)).isInstanceOf(IOException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\u0001: a",
        "A: 1\r\nA\u0001: 2",
        "A: 1\r\nA : 2",
        " folded: a",
        "Two words: a",
        "Na(me): a",
        "caf\u00e9: a"
    })
    void failsOnAHeaderNameThatIsNotAToken(String headers) throws Exception {
        try (CannedServer server = new CannedServer("HTTP/1.1 200 OK\r\n" + headers
                + "\r\nContent-Length: 0\r\n\r\n")) {
            assertThatThrownBy(() -> body(server)).isInstanceOf(IOException.class)
                    .hasMessageContaining("Unreadable headers");
        }
    }

    // Without either, a connection cut early looks the same as the end of the file.
    @Test
    void refusesABodyOfUnknownLengthOverHttps() throws Exception {
        try (TlsServer server = new TlsServer("HTTP/1.1 200 OK\r\n\r\nhalf a fi")) {
            assertThatThrownBy(() -> transport(scrambling(tls.getSocketFactory()))
                    .get(server.url("good.example"), HERE, (status, headers, in) -> in.readAllBytes()))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("how long");
        }
    }

    @Test
    void stillTellsTheStatusOfAnAnswerWhoseLengthIsUnknown() throws Exception {
        try (TlsServer server = new TlsServer("HTTP/1.1 403 Forbidden\r\n\r\nno")) {
            int status = transport(scrambling(tls.getSocketFactory()))
                    .get(server.url("good.example"), HERE, (code, headers, in) -> code);

            assertThat(status).isEqualTo(403);
        }
    }

    @Test
    void readsAChunkedBodyOverHttps() throws Exception {
        try (TlsServer server = new TlsServer(
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n0\r\n\r\n")) {
            byte[] body = transport(scrambling(tls.getSocketFactory()))
                    .get(server.url("good.example"), HERE, (status, headers, in) -> in.readAllBytes());

            assertThat(body).asString().isEqualTo("abc");
        }
    }

    @Test
    void doesNotReadEndlessHeaders() throws Exception {
        try (CannedServer server = new CannedServer("HTTP/1.1 200 OK\r\n" + "A: b\r\n".repeat(20_000) + "\r\n",
                CannedServer.Close.AFTER_THE_CLIENT)) {
            assertThatThrownBy(() -> body(server)).hasMessageContaining("headers");
        }
    }

    private String body(CannedServer server) throws Exception {
        return transport.get(server.url("/"), HERE,
                (status, headers, in) -> new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }

    /** Answers one request with fixed bytes. */
    private static final class CannedServer implements AutoCloseable {

        /**
         * AT_ONCE ends an answer by closing. A large one has to wait for the client: the HTTP filter of
         * some antivirus products loses it, even within the computer, if the close follows straight on.
         */
        enum Close { AT_ONCE, AFTER_THE_CLIENT }

        private final ServerSocket server = new ServerSocket(0, 1, HERE);
        final CompletableFuture<List<String>> received = new CompletableFuture<>();

        CannedServer(String answer) throws IOException {
            this(answer, Close.AT_ONCE);
        }

        CannedServer(String answer, Close close) throws IOException {
            Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    List<String> lines = new ArrayList<>();
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
                    for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                        lines.add(line);
                    }
                    received.complete(lines);
                    OutputStream out = socket.getOutputStream();
                    out.write(answer.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    if (close == Close.AFTER_THE_CLIENT) {
                        in.transferTo(Writer.nullWriter());
                    }
                } catch (IOException e) {
                    received.completeExceptionally(e);
                }
            });
        }

        URI url(String path) {
            return URI.create("http://investor.example:" + server.getLocalPort() + path);
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    /** Answers one request over TLS, on a scrambled wire. */
    private static final class TlsServer implements AutoCloseable {

        private final ServerSocket server = new ServerSocket(0, 1, HERE);
        final CompletableFuture<String> requested = new CompletableFuture<>();

        TlsServer() throws IOException {
            this("HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\nsecret");
        }

        TlsServer(String answer) throws IOException {
            Thread.ofVirtual().start(() -> {
                try (Socket plain = server.accept();
                        SSLSocket socket = (SSLSocket) tls.getSocketFactory()
                                .createSocket(new Scrambled(plain), "client", plain.getPort(), true)) {
                    socket.setUseClientMode(false);
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
                    String first = in.readLine();
                    for (String line = first; line != null && !line.isEmpty(); line = in.readLine()) {
                        // The rest of the request.
                    }
                    requested.complete(first);
                    socket.getOutputStream().write(answer.getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    requested.completeExceptionally(e);
                }
            });
        }

        URI url(String host) {
            return URI.create("https://" + host + ":" + server.getLocalPort() + "/");
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    private static SSLSocketFactory scrambling(SSLSocketFactory real) {
        SSLSocketFactory factory = mock(SSLSocketFactory.class);
        try {
            when(factory.createSocket(any(Socket.class), anyString(), anyInt(), anyBoolean()))
                    .thenAnswer(call -> real.createSocket(new Scrambled(call.getArgument(0)), call.getArgument(1),
                            (int) call.getArgument(2), (boolean) call.getArgument(3)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return factory;
    }

    /**
     * Flips every byte on the wire. Some antivirus products answer TLS connections, even ones within
     * the computer, with a certificate of their own; they leave these alone. Each write has to leave
     * as one block: sent a byte at a time, an answer is now and then lost on the way.
     */
    private static final class Scrambled extends Socket {

        private final Socket wire;

        Scrambled(Socket wire) {
            this.wire = wire;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new FilterInputStream(wire.getInputStream()) {
                @Override
                public int read() throws IOException {
                    int next = super.read();
                    return next < 0 ? next : next ^ 0xff;
                }

                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    int read = super.read(buffer, offset, length);
                    for (int i = offset; i < offset + read; i++) {
                        buffer[i] ^= (byte) 0xff;
                    }
                    return read;
                }
            };
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            return new FilterOutputStream(wire.getOutputStream()) {
                @Override
                public void write(int next) throws IOException {
                    out.write(next ^ 0xff);
                }

                @Override
                public void write(byte[] buffer, int offset, int length) throws IOException {
                    byte[] flipped = Arrays.copyOfRange(buffer, offset, offset + length);
                    for (int i = 0; i < flipped.length; i++) {
                        flipped[i] ^= (byte) 0xff;
                    }
                    out.write(flipped);
                }
            };
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public InetAddress getInetAddress() {
            return wire.getInetAddress();
        }

        @Override
        public int getPort() {
            return wire.getPort();
        }

        @Override
        public synchronized void close() throws IOException {
            wire.close();
        }
    }
}
