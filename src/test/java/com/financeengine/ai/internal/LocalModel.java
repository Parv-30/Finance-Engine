package com.financeengine.ai.internal;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A server on this machine that stands in for the model service. */
final class LocalModel implements AutoCloseable {

    record Received(String method, String path, Map<String, List<String>> headers, String body) {
    }

    private record Answer(int status, String body, Map<String, String> headers, boolean stall,
            boolean stallMidBody) {
    }

    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final CountDownLatch closing = new CountDownLatch(1);
    private final List<Received> requests = new CopyOnWriteArrayList<>();
    private volatile Answer answer;
    private volatile Runnable whenAsked = () -> { };

    LocalModel() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.setExecutor(threads);
        server.createContext("/", exchange -> {
            requests.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    Map.copyOf(exchange.getRequestHeaders()),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            whenAsked.run();
            Answer now = answer;
            try (exchange) {
                if (now.stall()) {
                    await();
                    return;
                }
                now.headers().forEach(exchange.getResponseHeaders()::add);
                byte[] body = now.body().getBytes(StandardCharsets.UTF_8);
                if (now.stallMidBody()) {
                    exchange.sendResponseHeaders(now.status(), 0);
                    exchange.getResponseBody().write(body);
                    exchange.getResponseBody().flush();
                    await();
                    return;
                }
                exchange.sendResponseHeaders(now.status(), body.length == 0 ? -1 : body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        reply("a reply");
    }

    URI baseUrl() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
    }

    List<Received> requests() {
        return requests;
    }

    /** A normal answer; the text must need no JSON escaping. */
    void reply(String text) {
        answer(200, completion(text, "stop"));
    }

    static String completion(String text, String finishReason) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + text
                + "\"},\"finish_reason\":\"" + finishReason + "\"}],"
                + "\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}}";
    }

    void answer(int status, String body) {
        answer(status, body, Map.of());
    }

    void answer(int status, String body, Map<String, String> headers) {
        answer = new Answer(status, body, headers, false, false);
    }

    /** Runs while a request is being answered, such as to let time pass. */
    void whenAsked(Runnable action) {
        whenAsked = action;
    }

    void stall() {
        answer = new Answer(200, "", Map.of(), true, false);
    }

    void stallMidBody() {
        answer = new Answer(200, "{\"choices\":", Map.of(), false, true);
    }

    private void await() {
        try {
            closing.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        threads.close();
    }
}
