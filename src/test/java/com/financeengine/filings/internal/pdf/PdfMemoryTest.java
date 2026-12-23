package com.financeengine.filings.internal.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reads in a second JVM, so that the stated heap is the real limit. */
class PdfMemoryTest {

    private static final String HEAP = "-Xmx64m";
    private static final int PAGES = 300;

    @TempDir
    Path directory;

    @Test
    void readsEveryPageOfA300PageFileIn64MegabytesOfHeap() throws IOException, InterruptedException {
        Path file;
        try (MadePdf made = new MadePdf()) {
            for (int i = 0; i < PAGES; i++) {
                made.page().figures(60, 50);
            }
            file = made.save(directory, "long.pdf");
        }
        Path output = directory.resolve("output.txt");

        Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), HEAP,
                "-Djava.awt.headless=true", "-cp", System.getProperty("java.class.path"),
                Reader.class.getName(), file.toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();

        assertThat(process.waitFor(3, TimeUnit.MINUTES)).isTrue();
        String printed = Files.readString(output, StandardCharsets.ISO_8859_1);
        assertThat(process.exitValue()).as(printed).isZero();
        assertThat(printed).contains("words=60000");
    }

    public static final class Reader {
        public static void main(String[] args) {
            try (PdfDocument pdf = PdfDocument.open(Path.of(args[0]), PdfLimits.DEFAULTS, Clock.systemUTC())) {
                long words = 0;
                for (int page = 1; page <= pdf.pageCount(); page++) {
                    words += pdf.words(page).size();
                    pdf.linesInFileOrder(page);
                }
                pdf.png(pdf.pageCount());
                System.out.println("words=" + words);
            }
        }
    }
}
