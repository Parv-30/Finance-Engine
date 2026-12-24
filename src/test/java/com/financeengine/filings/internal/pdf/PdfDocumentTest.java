package com.financeengine.filings.internal.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfDocumentTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final PdfLimits LIMITS = PdfLimits.DEFAULTS;

    @TempDir
    Path directory;

    @Test
    void givesEveryWordOfAPageWithItsPosition() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "Trade receivables")
                    .textEndingAt(400, 100, "1,234").textEndingAt(400, 114, "(56)")
                    .page().text(50, 100, "Second");
            try (PdfDocument pdf = open(made.save(directory, "words.pdf"))) {
                assertThat(pdf.pageCount()).isEqualTo(2);
                assertThat(pdf.words(1)).extracting(TextPiece::text)
                        .containsExactly("Trade", "receivables", "1,234", "(56)");
                TextPiece first = pdf.words(1).get(0);
                assertThat(first.left()).isCloseTo(50f, within(0.5f));
                assertThat(first.baseline()).isCloseTo(100f, within(0.5f));
                assertThat(first.height()).isPositive();
                assertThat(pdf.words(1).get(2).right()).isCloseTo(400f, within(0.5f));
                assertThat(pdf.words(1).get(3).right()).isCloseTo(400f, within(0.5f));
                assertThat(pdf.words(2)).extracting(TextPiece::text).containsExactly("Second");
            }
        }
    }

    @Test
    void givesLinesByPositionAndAlsoInTheOrderOfTheFile() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 300, "drawn first").text(50, 100, "drawn second");
            try (PdfDocument pdf = open(made.save(directory, "order.pdf"))) {
                assertThat(pdf.lines(1)).containsExactly("drawn second", "drawn first");
                assertThat(pdf.linesInFileOrder(1)).containsExactly("drawn first", "drawn second");
            }
        }
    }

    @Test
    void leavesOutWordsThatRunAnotherWayFromMostOfThePage() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(100, 100, "Balance of the page text").sideways(20, 400, "margin");
            try (PdfDocument pdf = open(made.save(directory, "sideways.pdf"))) {
                assertThat(pdf.words(1)).extracting(TextPiece::text).doesNotContain("margin").hasSize(5);
            }
        }
    }

    @Test
    void aScannedPageHasNoTextButCanStillBeSeen() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().picture();
            try (PdfDocument pdf = open(made.save(directory, "scan.pdf"))) {
                assertThat(pdf.words(1)).isEmpty();
                assertThat(pdf.lines(1)).isEmpty();
                assertThat(pdf.linesInFileOrder(1)).isEmpty();
                assertThat(image(pdf.png(1)).getWidth()).isGreaterThan(900);
            }
        }
    }

    @Test
    void drawsAHugePageWithinThePixelLimit() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page(new PDRectangle(14_000, 14_000)).text(50, 100, "large");
            try (PdfDocument pdf = open(made.save(directory, "huge.pdf"))) {
                BufferedImage image = image(pdf.png(1));
                assertThat((long) image.getWidth() * image.getHeight())
                        .isLessThanOrEqualTo(LIMITS.maxImagePixels());
            }
        }
    }

    // Within the pixel limit, but far too tall for anything to show.
    @Test
    void drawsAVeryNarrowPageWithNoSideTooLong() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page(new PDRectangle(20, 14_000)).text(1, 100, "x");
            try (PdfDocument pdf = open(made.save(directory, "narrow.pdf"))) {
                BufferedImage image = image(pdf.png(1));
                assertThat(Math.max(image.getWidth(), image.getHeight())).isLessThanOrEqualTo(4_000);
            }
        }
    }

    @Test
    void refusesAPageNumberThatDoesNotExist() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page();
            try (PdfDocument pdf = open(made.save(directory, "one.pdf"))) {
                assertThatThrownBy(() -> pdf.words(0)).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> pdf.png(2)).isInstanceOf(IllegalArgumentException.class);
            }
        }
    }

    @Test
    void refusesAFileThatNeedsAPassword() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "secret").encrypt("owner", "user");
            assertRefused(made.save(directory, "locked.pdf"), LIMITS, PdfRefusedException.Reason.ENCRYPTED);
        }
    }

    @Test
    void refusesAnEncryptedFileThatOpensWithoutAPassword() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "restricted").encrypt("owner", "");
            assertRefused(made.save(directory, "restricted.pdf"), LIMITS, PdfRefusedException.Reason.ENCRYPTED);
        }
    }

    @Test
    void refusesAFileThatIsNotAPdfWithoutRepeatingItsPathOrContent() throws IOException {
        Path file = Files.writeString(directory.resolve("private-name.pdf"), "private words");
        assertThatThrownBy(() -> open(file))
                .isInstanceOfSatisfying(PdfRefusedException.class, refused -> {
                    assertThat(refused.reason()).isEqualTo(PdfRefusedException.Reason.UNREADABLE);
                    assertThat(refused.getMessage()).doesNotContain("private");
                    assertThat(refused.getCause()).isNull();
                });
    }

    @Test
    void refusesAFileOverTheSizeOrPageLimit() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().page().page();
            Path file = made.save(directory, "three.pdf");
            assertRefused(file, limits(100, 1_000, 1_000_000), PdfRefusedException.Reason.TOO_LARGE);
            assertRefused(file, limits(1_000_000, 2, 1_000_000), PdfRefusedException.Reason.TOO_MANY_PAGES);
        }
    }

    @Test
    void refusesAPageWithTooMuchText() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "more than ten characters");
            PdfLimits few = new PdfLimits(1_000_000, 10, Duration.ofMinutes(1), 10, 1_000_000, 1_000_000);
            try (PdfDocument pdf = PdfDocument.open(made.save(directory, "full.pdf"), few, CLOCK)) {
                assertThatThrownBy(() -> pdf.words(1)).isInstanceOfSatisfying(PdfRefusedException.class,
                        refused -> assertThat(refused.reason())
                                .isEqualTo(PdfRefusedException.Reason.TOO_COMPLEX));
            }
        }
    }

    @Test
    void refusesAPageWhoseContentExpandsPastTheLimit() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "x".repeat(5_000));
            Path file = made.save(directory, "bomb.pdf");
            assertThat(Files.size(file)).isLessThan(4_000);
            try (PdfDocument pdf = PdfDocument.open(file, limits(1_000_000, 10, 4_000), CLOCK)) {
                assertTooComplex(() -> pdf.lines(1));
                assertTooComplex(() -> pdf.png(1));
            }
        }
    }

    @Test
    void countsAStreamWithADictionaryHeaderTheWayItIsUnpacked() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "replaced").dictionaryHeaderContent(" ".repeat(50_000));
            Path file = made.save(directory, "dictionary.pdf");
            assertThat(Files.size(file)).isLessThan(4_000);
            try (PdfDocument pdf = PdfDocument.open(file, limits(1_000_000, 10, 4_000), CLOCK)) {
                assertTooComplex(() -> pdf.words(1));
                assertTooComplex(() -> pdf.png(1));
            }
        }
    }

    @Test
    void readsASmallStreamWithADictionaryHeader() throws IOException {
        try (MadePdf made = new MadePdf()) {
            // The font resource is left by the text that the stream replaces.
            made.page().text(50, 100, "replaced")
                    .dictionaryHeaderContent("BT /F1 10 Tf 50 700 Td (kept) Tj ET");
            try (PdfDocument pdf = open(made.save(directory, "small.pdf"))) {
                assertThat(pdf.words(1)).extracting(TextPiece::text).containsExactly("kept");
            }
        }
    }

    @Test
    void looksAtTheTimeBetweenTheInstructionsOfAPage() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().figures(60, 10);
            Path file = made.save(directory, "busy.pdf");
            // Opening and starting the page read the time twice, well within ten seconds.
            PdfLimits tenSeconds = new PdfLimits(
                    1_000_000, 10, Duration.ofSeconds(10), 100_000, 1_000_000, 1_000_000);
            List<Consumer<PdfDocument>> works = List.of(pdf -> pdf.words(1), pdf -> pdf.png(1));
            for (Consumer<PdfDocument> work : works) {
                MovableClock clock = new MovableClock();
                clock.step = Duration.ofSeconds(1);
                try (PdfDocument pdf = PdfDocument.open(file, tenSeconds, clock)) {
                    assertThatThrownBy(() -> work.accept(pdf)).isInstanceOfSatisfying(
                            PdfRefusedException.class, refused -> assertThat(refused.reason())
                                    .isEqualTo(PdfRefusedException.Reason.TIMED_OUT));
                }
            }
        }
    }

    @Test
    void stopsWhenTheTimeLimitHasPassed() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().text(50, 100, "slow");
            MovableClock clock = new MovableClock();
            try (PdfDocument pdf = PdfDocument.open(made.save(directory, "slow.pdf"), LIMITS, clock)) {
                clock.now = clock.now.plus(LIMITS.timeout()).plusSeconds(1);
                for (Runnable work : new Runnable[] {() -> pdf.words(1), () -> pdf.png(1)}) {
                    assertThatThrownBy(work::run).isInstanceOfSatisfying(PdfRefusedException.class,
                            refused -> assertThat(refused.reason())
                                    .isEqualTo(PdfRefusedException.Reason.TIMED_OUT));
                }
            }
        }
    }

    private static void assertRefused(Path file, PdfLimits limits, PdfRefusedException.Reason reason) {
        assertThatThrownBy(() -> PdfDocument.open(file, limits, CLOCK))
                .isInstanceOfSatisfying(PdfRefusedException.class,
                        refused -> assertThat(refused.reason()).isEqualTo(reason));
    }

    private static void assertTooComplex(Runnable work) {
        assertThatThrownBy(work::run).isInstanceOfSatisfying(PdfRefusedException.class,
                refused -> assertThat(refused.reason()).isEqualTo(PdfRefusedException.Reason.TOO_COMPLEX));
    }

    private static PdfLimits limits(long bytes, int pages, long contentBytes) {
        return new PdfLimits(bytes, pages, Duration.ofMinutes(1), 100_000, contentBytes, 1_000_000);
    }

    private static PdfDocument open(Path file) {
        return PdfDocument.open(file, LIMITS, CLOCK);
    }

    private static BufferedImage image(byte[] png) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(png));
    }

    private static final class MovableClock extends Clock {
        private Instant now = CLOCK.instant();
        private Duration step = Duration.ZERO;

        @Override
        public Instant instant() {
            Instant read = now;
            now = now.plus(step);
            return read;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
