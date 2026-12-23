package com.financeengine.marketdata.internal.nav.workflow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** A web server on this machine that serves the made-up NAV files in place of the publisher. */
public final class FakePublisher implements AutoCloseable {

    public static final String LATEST = "/latest";
    public static final String HISTORY = "/history";

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final CountDownLatch closing = new CountDownLatch(1);
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicBoolean stallNext = new AtomicBoolean();
    private final int port;
    private HttpServer server;
    private volatile int status = 200;

    public FakePublisher() {
        server = listen(0);
        port = server.getAddress().getPort();
    }

    public String latestUrl() {
        return url(LATEST);
    }

    public String historyUrl() {
        return url(HISTORY);
    }

    /** The path and query of each request received. */
    public List<String> requests() {
        return requests;
    }

    /** Answers every request with this status and no body, unless it is 200. */
    public void answer(int newStatus) {
        status = newStatus;
    }

    /** The next request gets the start of its file and then nothing more. */
    public void stallNextRequest() {
        stallNext.set(true);
    }

    /** Refuses connections until {@link #restart()}. */
    public void stop() {
        server.stop(0);
    }

    public void restart() {
        server = listen(port);
    }

    public void reset() {
        requests.clear();
        status = 200;
        stallNext.set(false);
    }

    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        threads.close();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    private HttpServer listen(int onPort) {
        try {
            HttpServer listening = HttpServer.create(
                    new InetSocketAddress(InetAddress.getByName("127.0.0.1"), onPort), 0);
            listening.setExecutor(threads);
            listening.createContext(LATEST, exchange -> serve(exchange, "latest-nav-sample.txt"));
            listening.createContext(HISTORY, exchange -> serve(exchange, "history-nav-sample.txt"));
            listening.start();
            return listening;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void serve(HttpExchange exchange, String file) throws IOException {
        requests.add(exchange.getRequestURI().toString());
        try (HttpExchange open = exchange) {
            if (status != 200) {
                open.sendResponseHeaders(status, -1);
                return;
            }
            byte[] body = Files.readAllBytes(Path.of("src", "test", "resources", "marketdata", "nav", file));
            open.sendResponseHeaders(200, 0);
            OutputStream out = open.getResponseBody();
            if (stallNext.compareAndSet(true, false)) {
                out.write(body, 0, body.length / 2);
                out.flush();
                awaitClose();
                return;
            }
            out.write(body);
        }
    }

    private void awaitClose() {
        try {
            closing.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
