package com.financeengine.interestseval;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * A Neo4j server of the evaluation's own: the installed program, with its data, logs and settings in a
 * temporary folder and on another port, so that nothing of the installation is changed. The only copy
 * made of anything is the installation's password hash, deleted with the folder.
 */
final class NeoServer implements AutoCloseable {

    static final int PORT = 17687;
    static final String URI = "bolt://127.0.0.1:" + PORT;

    private static final Duration PATIENCE = Duration.ofSeconds(120);
    private static final List<String> OWN_SETTINGS = List.of("server.bolt.", "server.http.", "server.https.",
            "server.directories.");

    private final Path home;
    private final Path work;
    private final Thread onExit = new Thread(this::kill);
    private Process process;

    NeoServer(Path home) {
        this.home = home;
        try {
            work = Files.createTempDirectory("interest-eval-neo4j");
            configure();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (listening()) {
            throw new IllegalStateException("Port " + PORT + " is taken");
        }
        Runtime.getRuntime().addShutdownHook(onExit);
    }

    private void configure() throws IOException {
        Path conf = Files.createDirectory(work.resolve("conf"));
        try (Stream<Path> files = Files.list(home.resolve("conf"))) {
            for (Path file : files.toList()) {
                Files.copy(file, conf.resolve(file.getFileName()));
            }
        }
        Path settings = conf.resolve("neo4j.conf");
        List<String> lines = new ArrayList<>(Files.readAllLines(settings).stream()
                .filter(line -> OWN_SETTINGS.stream().noneMatch(line.strip()::startsWith))
                .toList());
        String folder = work.toString().replace('\\', '/');
        lines.add("server.bolt.enabled=true");
        lines.add("server.bolt.listen_address=127.0.0.1:" + PORT);
        lines.add("server.bolt.advertised_address=127.0.0.1:" + PORT);
        lines.add("server.http.enabled=false");
        lines.add("server.https.enabled=false");
        lines.add("server.directories.data=" + folder + "/data");
        lines.add("server.directories.transaction.logs.root=" + folder + "/data/transactions");
        lines.add("server.directories.logs=" + folder + "/logs");
        lines.add("server.directories.run=" + folder + "/run");
        Files.write(settings, lines);
        Path dbms = Files.createDirectories(work.resolve("data/dbms"));
        Files.copy(home.resolve("data/dbms/auth.ini"), dbms.resolve("auth.ini"));
    }

    /** Returns once the server accepts connections. */
    void start() {
        ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c",
                home.resolve("bin/neo4j.bat").toString(), "console")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(work.resolve("console.log").toFile()));
        builder.environment().put("NEO4J_HOME", home.toString());
        builder.environment().put("NEO4J_CONF", work.resolve("conf").toString());
        builder.environment().remove("NEO4J_PASSWORD");
        builder.environment().remove("DB_PASSWORD");
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        long until = System.nanoTime() + PATIENCE.toNanos();
        while (!listening()) {
            if (!process.isAlive() || System.nanoTime() > until) {
                throw new IllegalStateException("Neo4j did not start: " + console());
            }
            pause();
        }
    }

    /** Ends the processes this started, without warning to the server. */
    void kill() {
        if (process == null) {
            return;
        }
        List<ProcessHandle> all = new ArrayList<>(process.descendants().toList());
        all.add(process.toHandle());
        all.forEach(ProcessHandle::destroyForcibly);
        all.forEach(handle -> handle.onExit().join());
        process = null;
        while (listening()) {
            pause();
        }
    }

    /** Removes the graph's files, leaving the users and their passwords. Only while stopped. */
    void wipeGraph() {
        if (process != null) {
            throw new IllegalStateException("The server is running");
        }
        delete(work.resolve("data/databases/neo4j"));
        delete(work.resolve("data/transactions/neo4j"));
    }

    @Override
    public void close() {
        kill();
        delete(work);
        Runtime.getRuntime().removeShutdownHook(onExit);
    }

    private String console() {
        try {
            return Files.readString(work.resolve("console.log"));
        } catch (IOException e) {
            return "no output";
        }
    }

    private static boolean listening() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", PORT), 200);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void pause() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
