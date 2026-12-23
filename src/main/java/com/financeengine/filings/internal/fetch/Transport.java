package com.financeengine.filings.internal.fetch;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * One GET over its own connection: no redirect followed, no cookie, proxy or credentials, and a
 * limit on the time taken by all of it.
 *
 * <p>Written here because HttpClient and HttpURLConnection send a GET again when the server drops
 * the connection without answering, and look the name up for themselves after it has been checked.
 */
final class Transport {

    private static final int CONNECT_MILLIS = 10_000;
    private static final int LARGEST_HEAD = 64 * 1024;
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    interface ResponseReader<T> {
        T read(int status, HttpHeaders headers, InputStream body) throws IOException;
    }

    private record Head(int status, HttpHeaders headers) {
    }

    private final String userAgent;
    private final Duration deadline;
    private final SSLSocketFactory tls;

    Transport(String userAgent, Duration deadline, SSLSocketFactory tls) {
        this.userAgent = userAgent;
        this.deadline = deadline;
        this.tls = tls;
    }

    /** @param address where to connect; the certificate is still checked against the host of the URL */
    <T> T get(URI url, InetAddress address, ResponseReader<T> reader) throws IOException, InterruptedException {
        boolean secure = "https".equalsIgnoreCase(url.getScheme());
        int port = url.getPort() >= 0 ? url.getPort() : secure ? 443 : 80;
        AtomicBoolean expired = new AtomicBoolean();
        try (Socket plain = new Socket(Proxy.NO_PROXY)) {
            // Closing the socket ends a connect, read or write that would otherwise go on.
            Thread watchdog = Thread.ofVirtual().start(() -> expire(plain, expired));
            try {
                plain.connect(new InetSocketAddress(address, port), CONNECT_MILLIS);
                plain.setSoTimeout(Math.toIntExact(deadline.toMillis()));
                try (Socket socket = secure ? secured(plain, url.getHost(), port) : plain) {
                    socket.getOutputStream().write(request(url));
                    InputStream in = new BufferedInputStream(socket.getInputStream());
                    Head head = head(in);
                    return reader.read(head.status(), head.headers(), new Unexpired(body(head, in, secure), expired));
                }
            } catch (IOException e) {
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                throw expired.get() ? new IOException("Not finished within " + deadline, e) : e;
            } finally {
                watchdog.interrupt();
            }
        }
    }

    private void expire(Socket socket, AtomicBoolean expired) {
        try {
            Thread.sleep(deadline);
            expired.set(true);
            socket.close();
        } catch (InterruptedException e) {
            // The request ended in time.
        } catch (IOException e) {
            // Nothing more can be done with a socket that will not close.
        }
    }

    private Socket secured(Socket plain, String host, int port) throws IOException {
        SSLSocket socket = (SSLSocket) tls.createSocket(plain, host, port, true);
        SSLParameters parameters = socket.getSSLParameters();
        // Without this the certificate's name is not compared with the host.
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(parameters);
        socket.startHandshake();
        return socket;
    }

    // A URI holds no space or line break, so nothing in it can add a line to the request.
    private byte[] request(URI url) {
        URI ascii = URI.create(url.toASCIIString());
        String path = ascii.getRawPath().isEmpty() ? "/" : ascii.getRawPath();
        String query = ascii.getRawQuery() == null ? "" : "?" + ascii.getRawQuery();
        String port = url.getPort() < 0 ? "" : ":" + url.getPort();
        return ("GET " + path + query + " HTTP/1.1\r\n"
                + "Host: " + url.getHost() + port + "\r\n"
                + "User-Agent: " + userAgent + "\r\n"
                + "Accept: */*\r\n"
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static Head head(InputStream in) throws IOException {
        int left = LARGEST_HEAD;
        while (true) {
            String statusLine = line(in, left);
            left -= statusLine.length() + 2;
            if (!statusLine.matches("HTTP/1\\.[01] [0-9]{3}( .*)?")) {
                throw new IOException("Not an HTTP answer");
            }
            int status = Integer.parseInt(statusLine.substring(9, 12));
            Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (String header = line(in, left); !header.isEmpty(); header = line(in, left)) {
                left -= header.length() + 2;
                int colon = header.indexOf(':');
                // A token exactly: a name with space around it is read differently by different readers.
                if (colon < 1 || !HEADER_NAME.matcher(header.substring(0, colon)).matches()) {
                    throw new IOException("Unreadable headers");
                }
                headers.computeIfAbsent(header.substring(0, colon), name -> new ArrayList<>())
                        .add(header.substring(colon + 1).strip());
            }
            // 1xx answers come before the real one.
            if (status >= 200) {
                return new Head(status, HttpHeaders.of(headers, (name, value) -> true));
            }
        }
    }

    private static String line(InputStream in, int limit) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int next = in.read(); next != '\n'; next = in.read()) {
            if (next < 0) {
                throw new IOException("The connection ended inside the headers");
            }
            if (line.length() >= limit) {
                throw new IOException("Too long headers");
            }
            line.append((char) next);
        }
        int end = line.length();
        return end > 0 && line.charAt(end - 1) == '\r' ? line.substring(0, end - 1) : line.toString();
    }

    private static InputStream body(Head head, InputStream in, boolean secure) throws IOException {
        List<String> codings = head.headers().allValues("Transfer-Encoding");
        if (!codings.isEmpty()) {
            if (codings.size() != 1 || !codings.getFirst().equalsIgnoreCase("chunked")) {
                throw new IOException("Unreadable transfer coding " + codings);
            }
            return new Chunked(in);
        }
        List<String> lengths = head.headers().allValues("Content-Length").stream().distinct().toList();
        if (lengths.isEmpty()) {
            // Over HTTPS a cut connection could pass for the end. Refused only on reading, so
            // that the status is still known.
            return secure ? new Unmeasured(in) : in;
        }
        if (lengths.size() != 1 || !lengths.getFirst().matches("[0-9]{1,18}")) {
            throw new IOException("Unreadable content length " + lengths);
        }
        return new Counted(in, Long.parseLong(lengths.getFirst()));
    }

    /** A body read only through {@link #read(byte[], int, int)}. */
    private abstract static class Body extends FilterInputStream {

        Body(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
        }

        @Override
        public long skip(long bytes) throws IOException {
            int read = read(new byte[(int) Math.clamp(bytes, 0, 8192)]);
            return Math.max(read, 0);
        }
    }

    private static final class Unmeasured extends Body {

        Unmeasured(InputStream in) {
            super(in);
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            throw new IOException("The answer does not say how long its body is");
        }
    }

    /** Exactly as many bytes as were announced. */
    private static final class Counted extends Body {

        private long left;

        Counted(InputStream in, long length) {
            super(in);
            this.left = length;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0 || left == 0) {
                return length == 0 ? 0 : -1;
            }
            int read = super.read(buffer, offset, (int) Math.min(length, left));
            if (read < 0) {
                throw new IOException("The connection ended " + left + " bytes early");
            }
            left -= read;
            return read;
        }
    }

    private static final class Chunked extends Body {

        private long leftInChunk;
        private boolean started;
        private boolean ended;

        Chunked(InputStream in) {
            super(in);
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            if (leftInChunk == 0 && !ended) {
                nextChunk();
            }
            if (ended) {
                return -1;
            }
            int read = super.read(buffer, offset, (int) Math.min(length, leftInChunk));
            if (read < 0) {
                throw new IOException("The connection ended inside a chunk");
            }
            leftInChunk -= read;
            return read;
        }

        private void nextChunk() throws IOException {
            if (started && !line(in, 2).isEmpty()) {
                throw new IOException("A chunk is longer than announced");
            }
            started = true;
            String size = line(in, 1024).split(";", 2)[0].strip();
            if (!size.matches("[0-9a-fA-F]{1,15}")) {
                throw new IOException("Unreadable chunk size");
            }
            leftInChunk = Long.parseLong(size, 16);
            // What may follow the last chunk is not needed, as the connection is closed.
            ended = leftInChunk == 0;
        }
    }

    /** A body cut off at the deadline must not pass for a complete one. */
    private static final class Unexpired extends Body {

        private final AtomicBoolean expired;

        Unexpired(InputStream body, AtomicBoolean expired) {
            super(body);
            this.expired = expired;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (expired.get()) {
                throw new IOException("The deadline passed");
            }
            return read;
        }
    }
}
