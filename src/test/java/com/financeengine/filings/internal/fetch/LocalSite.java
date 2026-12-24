package com.financeengine.filings.internal.fetch;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A web server on this machine that stands in for every site. A request for https://host/path
 * arrives as /host/path, so nothing ever leaves the computer.
 */
final class LocalSite implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, HttpHandler> pages = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<Headers> headers = new CopyOnWriteArrayList<>();
    private final CountDownLatch closing = new CountDownLatch(1);

    LocalSite() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/", exchange -> {
            String asked = exchange.getRequestURI().toString().substring(1);
            requests.add(asked);
            headers.add(exchange.getRequestHeaders());
            try (exchange) {
                HttpHandler page = pages.get(asked);
                if (page == null) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    page.handle(exchange);
                }
            }
        });
        server.start();
    }

    URI route(URI url) {
        String query = url.getRawQuery() == null ? "" : "?" + url.getRawQuery();
        return URI.create("http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":"
                + server.getAddress().getPort() + "/" + url.getHost() + url.getRawPath() + query);
    }

    /** Host and path of each request received. */
    List<String> requests() {
        return requests;
    }

    List<Headers> headers() {
        return headers;
    }

    void on(String page, HttpHandler handler) {
        pages.put(page, handler);
    }

    void serve(String page, int status, byte[] body, String... headerPairs) {
        on(page, exchange -> {
            for (int i = 0; i < headerPairs.length; i += 2) {
                exchange.getResponseHeaders().add(headerPairs[i], headerPairs[i + 1]);
            }
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
                keepOpen(exchange);
            }
        });
    }

    /**
     * Holds the connection until this site is closed, so that the client, which knows the length of
     * the body, closes first. The HTTP filter of some antivirus products loses a large answer, even
     * within the computer, if the server's close follows straight on it.
     */
    void keepOpen(HttpExchange exchange) throws IOException {
        exchange.getResponseBody().flush();
        try {
            closing.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void serve(String page, String body) {
        serve(page, 200, body.getBytes(StandardCharsets.UTF_8));
    }

    void status(String page, int status) {
        serve(page, status, new byte[0]);
    }

    void redirect(String page, String target) {
        serve(page, 302, new byte[0], "Location", target);
    }

    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        threads.shutdownNow();
    }
}
