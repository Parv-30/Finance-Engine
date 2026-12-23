package com.financeengine.support;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The application in a second process, on this one's test classpath, so that a test can kill it.
 *
 * <p>No secret is passed to it: it starts in the same directory with the same environment, and so
 * reads the database password where this process reads it. Its settings go on the command line, so
 * they must hold nothing private. It never empties the test database.
 */
public final class ChildApplication implements AutoCloseable {

    /** Followed by the database's name, in the output of a child that has started. */
    public static final String CONNECTED_TO = "child: connected to database ";

    private static final Set<Process> RUNNING = ConcurrentHashMap.newKeySet();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> RUNNING.forEach(Process::destroyForcibly)));
    }

    private final Process process;
    private final Path log;

    private ChildApplication(Process process, Path log) {
        this.process = process;
        this.log = log;
    }

    /**
     * @param mainClass {@link ChildMain}, or a class whose main method ends up calling it
     * @param name of the output file under {@code target/child-processes}
     */
    public static ChildApplication start(Class<?> mainClass, String name, Map<String, String> properties)
            throws IOException {
        List<String> command = new ArrayList<>(List.of(
                ProcessHandle.current().info().command().orElseThrow(),
                "-Xmx128m", "-XX:TieredStopAtLevel=1",
                mainClass.getName(),
                "--finance.test.reset-schemas=false",
                "--server.port=0"));
        properties.forEach((key, value) -> command.add("--" + key + "=" + value));
        Path log = Files.createDirectories(Path.of("target", "child-processes")).resolve(name + ".log");
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        // The environment rather than the command line, which is too short for it on Windows.
        builder.environment().put("CLASSPATH", System.getProperty("java.class.path"));
        builder.environment().put("APP_PASSWORD", DatabaseTest.APP_PASSWORD);
        Process process = builder.start();
        RUNNING.add(process);
        return new ChildApplication(process, log);
    }

    /** Waits until the output holds the text, and fails if the process ends or the time runs out. */
    public void awaitOutput(String text, Duration patience) throws InterruptedException {
        long deadline = System.nanoTime() + patience.toNanos();
        while (true) {
            // Asked first, so that what a process wrote just before ending is still read.
            boolean alive = process.isAlive();
            String output = output();
            if (output.contains(text)) {
                return;
            }
            if (!alive || System.nanoTime() > deadline) {
                throw new AssertionError("The child " + (alive ? "did not write \"" : "ended without writing \"")
                        + text + "\". Its output:\n" + output);
            }
            Thread.sleep(50);
        }
    }

    public String output() {
        try {
            // Not readString: a kill or a partial write can leave bytes that are not UTF-8.
            return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Lets the child past {@link ChildMain#awaitRelease()}. */
    public void release() throws IOException {
        OutputStream input = process.getOutputStream();
        input.write('\n');
        input.flush();
    }

    /** Ends the process at once, as a crash would: nothing in it gets to run. */
    public void kill() {
        process.destroyForcibly();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                throw new AssertionError("The child process " + process.pid() + " would not end");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while the child process was ending", e);
        }
        RUNNING.remove(process);
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    @Override
    public void close() {
        kill();
    }
}
