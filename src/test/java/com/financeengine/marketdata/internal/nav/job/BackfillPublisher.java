package com.financeengine.marketdata.internal.nav.job;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A server on this machine that makes up the history of whatever range it is asked for. */
final class BackfillPublisher implements AutoCloseable {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH);
    private static final String HEADER = "Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;"
            + "ISIN Div Reinvestment;Net Asset Value;Date";

    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final CountDownLatch closing = new CountDownLatch(1);
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<Long> arrivals = new CopyOnWriteArrayList<>();
    private final Map<String, String> replaced = new ConcurrentHashMap<>();
    private final Map<Integer, Kind> kinds = new ConcurrentHashMap<>();
    private final HttpServer server;
    private volatile int schemes = 3;
    private volatile int status = 200;
    private volatile int stallAt;

    BackfillPublisher() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(threads);
        server.createContext("/history", this::serve);
        server.start();
    }

    String historyUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/history";
    }

    /** Each request's range, as {@code from..to}. */
    List<String> requests() {
        return requests;
    }

    /** When each request arrived, as {@link System#nanoTime()}. */
    List<Long> arrivals() {
        return arrivals;
    }

    /** Scheme codes run from 1 to this. */
    void schemes(int count) {
        schemes = count;
    }

    /** The heading above a scheme's rows and its plan and option; without one, direct growth and no heading. */
    void describe(int scheme, String heading, String plan, String option) {
        kinds.put(scheme, new Kind(heading, plan, option));
    }

    void nav(int scheme, String date, String nav) {
        replaced.put(scheme + " " + date, nav);
    }

    void answer(int newStatus) {
        status = newStatus;
    }

    /** The request of this number, from 1, gets the start of its file and then nothing more. */
    void stallAt(int number) {
        stallAt = number;
    }

    void reset() {
        requests.clear();
        arrivals.clear();
        replaced.clear();
        kinds.clear();
        schemes = 3;
        status = 200;
        stallAt = 0;
    }

    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        threads.close();
    }

    private void serve(HttpExchange exchange) throws IOException {
        String[] query = exchange.getRequestURI().getQuery().split("[=&]");
        LocalDate from = LocalDate.parse(query[1], DATE);
        LocalDate to = LocalDate.parse(query[3], DATE);
        arrivals.add(System.nanoTime());
        requests.add(from + ".." + to);
        int number = requests.size();
        try (HttpExchange open = exchange) {
            if (status != 200) {
                if (status / 100 == 3) {
                    // Back to the same range, so that a client that follows asks again and again.
                    open.getResponseHeaders().add("Location", historyUrl() + "?" + exchange.getRequestURI().getQuery());
                }
                open.sendResponseHeaders(status, -1);
                return;
            }
            byte[] body = file(from, to);
            open.sendResponseHeaders(200, 0);
            OutputStream out = open.getResponseBody();
            if (number == stallAt) {
                out.write(body, 0, body.length / 2);
                out.flush();
                awaitClose();
                return;
            }
            out.write(body);
        }
    }

    private byte[] file(LocalDate from, LocalDate to) {
        List<LocalDate> days = from.datesUntil(to.plusDays(1))
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
                .toList();
        List<String> texts = new ArrayList<>(days.stream().map(DATE::format).toList());
        StringBuilder text = new StringBuilder(HEADER).append('\n');
        for (int scheme = 1; scheme <= schemes; scheme++) {
            Kind kind = kinds.getOrDefault(scheme, new Kind(null, "Direct Plan", "Growth"));
            if (kind.heading() != null) {
                text.append('\n').append(kind.heading()).append('\n');
            }
            for (int i = 0; i < days.size(); i++) {
                String nav = replaced.getOrDefault(scheme + " " + days.get(i), "10." + (1000 + scheme % 9000));
                text.append(scheme).append(";Made-up Mutual Fund Scheme ").append(scheme)
                        .append(" - Direct Plan - Growth;").append(kind.plan()).append(';').append(kind.option())
                        .append(";INF000TEST01;;")
                        .append(nav).append(';').append(texts.get(i)).append('\n');
            }
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private record Kind(String heading, String plan, String option) {
    }

    private void awaitClose() {
        try {
            closing.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
