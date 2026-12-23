package com.financeengine.marketdata.internal.nav.fetch;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/** One GET with a limit on its size and on the time taken by all of it. */
class Downloader {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final long maxBytes;
    private final Duration deadline;

    Downloader(long maxBytes, Duration deadline) {
        this.maxBytes = maxBytes;
        this.deadline = deadline;
    }

    /** Takes the body of a response. It must read to the end before it keeps anything. */
    interface BodyReader<T> {
        T read(InputStream body) throws IOException;
    }

    <T> T download(URI url, BodyReader<T> reader) throws IOException, InterruptedException {
        // NORMAL follows redirects, but never from HTTPS to HTTP.
        return download(url, reader, HttpClient.Redirect.NORMAL);
    }

    /** As {@link #download}, but one request only: a redirect is an answer without the file. */
    <T> T downloadUnredirected(URI url, BodyReader<T> reader) throws IOException, InterruptedException {
        return download(url, reader, HttpClient.Redirect.NEVER);
    }

    private <T> T download(URI url, BodyReader<T> reader, HttpClient.Redirect redirects)
            throws IOException, InterruptedException {
        // A client for each download, so that shutting it down ends that download and no other.
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(redirects)
                .build();
        // The request timeout of HttpClient stops counting once the headers arrive.
        AtomicBoolean expired = new AtomicBoolean();
        Thread watchdog = Thread.ofVirtual().start(() -> expire(client, expired));
        try {
            return exchange(client, url, reader, expired);
        } catch (IOException e) {
            if (expired.get()) {
                throw new IOException("Download of " + url + " was not finished within " + deadline, e);
            }
            throw e;
        } finally {
            watchdog.interrupt();
            client.shutdownNow();
            client.close();
        }
    }

    private void expire(HttpClient client, AtomicBoolean expired) {
        try {
            Thread.sleep(deadline);
            expired.set(true);
            client.shutdownNow();
        } catch (InterruptedException e) {
            // The download ended in time.
        }
    }

    private <T> T exchange(HttpClient client, URI url, BodyReader<T> reader, AtomicBoolean expired)
            throws IOException, InterruptedException {
        HttpResponse<InputStream> response =
                client.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new HttpStatusException(url, response.statusCode());
            }
            return reader.read(new LimitedStream(body, url, expired));
        }
    }

    /** Fails instead of passing on too many bytes, or ending as if complete after the deadline. */
    private class LimitedStream extends FilterInputStream {

        private final URI url;
        private final AtomicBoolean expired;
        private long count;

        LimitedStream(InputStream body, URI url, AtomicBoolean expired) {
            super(body);
            this.url = url;
            this.expired = expired;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (expired.get()) {
                throw new IOException("The deadline passed");
            }
            if (read > 0) {
                count += read;
                if (count > maxBytes) {
                    throw new IOException("Download of " + url + " is larger than " + maxBytes + " bytes");
                }
            }
            return read;
        }
    }
}
