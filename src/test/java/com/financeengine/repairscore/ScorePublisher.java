package com.financeengine.repairscore;

import com.financeengine.repairscore.Faults.Answer;
import com.financeengine.repairscore.Faults.Fault;
import com.financeengine.repairscore.Faults.Shape;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Serves the two made-up NAV files on this computer, healthy or with one fault of the catalogue. */
final class ScorePublisher {

    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
    private final HttpServer server;
    private volatile Fault fault;
    // The first run sees only the middle date, so that a repaired run has rows to add.
    private volatile boolean first = true;

    ScorePublisher() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/latest", exchange -> serve(exchange, false));
        server.createContext("/history", exchange -> serve(exchange, true));
        server.start();
    }

    String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    /** As before the publisher changed anything. */
    void healthy() {
        first = true;
        fault = null;
    }

    void change(Fault to) {
        first = false;
        fault = to;
    }

    /** The temporary failure passes. */
    void recover() {
        fault = null;
    }

    /** Every date the publisher has a price for after both runs. */
    List<LocalDate> allDates() {
        return List.of(today.minusDays(4), today.minusDays(3), today.minusDays(2));
    }

    private void serve(HttpExchange exchange, boolean history) throws IOException {
        Fault now = fault;
        try (exchange) {
            Answer answer = now != null && now.history() == history ? now.answer() : Answer.FILE;
            switch (answer) {
                case NOT_FOUND -> exchange.sendResponseHeaders(404, -1);
                case FAILS_FOR_A_WHILE -> exchange.sendResponseHeaders(500, -1);
                case EMPTY -> send(exchange, "");
                case ERROR_PAGE -> send(exchange,
                        "<!DOCTYPE html>\n<html><body>\n<h1>Service unavailable</h1>\n</body></html>\n");
                case FILE -> send(exchange, file(now != null && now.history() == history ? now : null, history));
            }
        }
    }

    private String file(Fault changed, boolean history) {
        List<LocalDate> priced = dates(history);
        Shape shape = changed == null ? Faults.builtIn(history) : changed.shape().apply(Faults.builtIn(history));
        if (changed == null) {
            return Faults.file(healthyFile(), shape, priced, priced);
        }
        List<LocalDate> dates = new ArrayList<>(priced);
        dates.replaceAll(date -> date.minusDays(changed.datesBack()));
        return Faults.file(changed, shape, dates, priced);
    }

    private static Fault healthyFile() {
        return new Fault("healthy", true, false, Answer.FILE, shape -> shape, null, row -> row, Faults.FUNDS, 0);
    }

    private List<LocalDate> dates(boolean history) {
        if (first) {
            return List.of(today.minusDays(3));
        }
        return history ? allDates() : List.of(today.minusDays(2));
    }

    private static void send(HttpExchange exchange, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            exchange.getResponseBody().write(body);
        }
    }

    void stop() {
        server.stop(0);
    }
}
