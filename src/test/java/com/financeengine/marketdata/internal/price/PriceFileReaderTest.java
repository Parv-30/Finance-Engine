package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PriceFileReaderTest {

    private static final String HEADER = "isin,trade_date,close,source\n";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);
    private final PriceFileReader reader = new PriceFileReader(List.of(new SimplePriceLayout()));

    @Test
    void readsEachLineWithItsNumberAndEveryDigit() {
        ReadPrices read = read("\uFEFF" + HEADER.replace("\n", "\r\n")
                + "INE000A01010,2026-12-23,345.60,made up\r\n\r\nINE000A02018,2026-12-24,240,made up\r\n");

        assertThat(read.held()).isEmpty();
        assertThat(read.rows()).extracting(PriceRow::isin).containsExactly("INE000A01010", "INE000A02018");
        assertThat(read.rows()).extracting(PriceRow::lineNumber).containsExactly(2, 4);
        assertThat(read.rows().getFirst().close().toPlainString()).isEqualTo("345.60");
        assertThat(read.rows().getFirst().date()).isEqualTo(LocalDate.of(2026, 12, 23));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "INE000A01010,2026-12-23,345.60",
        "INE000A01010,2026-12-23,345.60,a,b",
        "INE000A01010,2026-12-23,1,234.50,a",
        "ine000a01010,2026-12-23,345.60,a",
        "INE000A01010,23-12-2026,345.60,a",
        "INE000A01010,2026-02-30,345.60,a",
        "INE000A01010,2026-12-25,345.60,a",
        "INE000A01010,2026-12-23,0,a",
        "INE000A01010,2026-12-23,-5,a",
        "INE000A01010,2026-12-23,3e2,a",
        "INE000A01010,2026-12-23,NaN,a",
        "INE000A01010,2026-12-23,,a",
        "INE000A01010,2026-12-23,345.60,",
        "INE000A01010,2026-12-23,\"345.60\",a"
    })
    void anUnacceptableLineIsHeldAndTheRestAreRead(String line) {
        ReadPrices read = read(HEADER + line + "\nINE000A02018,2026-12-23,240,a\n");

        assertThat(read.rows()).extracting(PriceRow::isin).containsExactly("INE000A02018");
        assertThat(read.held()).singleElement().satisfies(held -> {
            assertThat(held.lineNumber()).isEqualTo(2);
            assertThat(held.rawLine()).isEqualTo(line);
            assertThat(held.reason()).isNotBlank();
            assertThat(held.price()).isNull();
        });
    }

    @Test
    void twoDifferentClosesForOneDayInAFileAreBothHeld() {
        ReadPrices read = read(HEADER + "INE000A01010,2026-12-23,10,a\nINE000A01010,2026-12-23,11,a\n"
                + "INE000A01010,2026-12-23,10.0,a\n");

        assertThat(read.rows()).isEmpty();
        assertThat(read.held()).extracting(HeldPriceLine::lineNumber).containsExactly(2, 3, 4);
        assertThat(read.held()).extracting(held -> held.price().close().toPlainString())
                .containsExactly("10", "11", "10.0");
    }

    @Test
    void theSameCloseTwiceIsReadOnce() {
        ReadPrices read = read(HEADER + "INE000A01010,2026-12-23,10,a\nINE000A01010,2026-12-23,10.00,a\n");

        assertThat(read.rows()).extracting(PriceRow::lineNumber).containsExactly(2);
        assertThat(read.held()).isEmpty();
    }

    @Test
    void aFileWithAnUnknownHeaderIsRejectedWhole() {
        assertThatThrownBy(() -> read("SYMBOL,CLOSE\nA,1\n")).isInstanceOf(PriceFileRejectedException.class)
                .hasMessageContaining("header");
        assertThatThrownBy(() -> read("")).isInstanceOf(PriceFileRejectedException.class);
    }

    @Test
    void aFileThatIsNotUtf8OrTooLargeIsRejectedWhole() {
        assertThatThrownBy(() -> reader.read(new byte[] {(byte) 0xC3, (byte) 0x28}, TODAY))
                .isInstanceOf(PriceFileRejectedException.class).hasMessageContaining("UTF-8");
        assertThatThrownBy(() -> reader.read(new byte[PriceFileReader.MAX_BYTES + 1], TODAY))
                .isInstanceOf(PriceFileRejectedException.class).hasMessageContaining("larger");
    }

    private ReadPrices read(String text) {
        return reader.read(text.getBytes(StandardCharsets.UTF_8), TODAY);
    }
}
