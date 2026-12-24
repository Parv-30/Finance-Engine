package com.financeengine.marketdata.internal.nav.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.financeengine.engine.api.PermanentStepException;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class NavParserTest {

    private static final String LATEST_HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final String HISTORY_HEADER = "Scheme Code;Scheme Name;Plan;Option;"
            + "ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;Net Asset Value;Date";

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void parsesTheLatestLayout(String lineEnd) throws IOException {
        ParsedNavFile file = parse(NavLayout.LATEST, fixture("latest-nav-sample.txt", lineEnd));

        assertThat(file.layout()).isEqualTo(NavLayout.LATEST);
        assertThat(file.unreadable()).isEmpty();
        assertThat(file.rows())
                .extracting(NavRow::lineNumber, NavRow::schemeCode, NavRow::isinGrowth, NavRow::isinReinvestment,
                        NavRow::name, NavRow::plan, NavRow::option, NavRow::nav, NavRow::date)
                .containsExactly(
                        tuple(7, 900001, "INF000TEST01", null, "Sample Equity Fund", "Direct Plan", "Growth",
                                new BigDecimal("12.3400"), LocalDate.of(2026, 12, 22)),
                        tuple(8, 900002, "INF000TEST02", "INF000TEST03", "Sample Equity Fund", "Regular Plan",
                                "IDCW", new BigDecimal("10.5000"), LocalDate.of(2026, 12, 22)),
                        tuple(14, 900003, null, null, "Example Debt Fund", null, null,
                                new BigDecimal("1002.12345678"), LocalDate.of(2018, 7, 2)),
                        tuple(15, 900004, "INF000TEST04", null, "Example Liquid Fund", "Direct Plan", "Growth",
                                new BigDecimal("0.0000"), LocalDate.of(2026, 12, 22)));
        assertThat(file.rows().getFirst().rawLine())
                .isEqualTo("900001;INF000TEST01;-;Sample Equity Fund;Direct Plan;Growth;12.3400;22-Dec-2026");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void parsesTheHistoryLayout(String lineEnd) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, fixture("history-nav-sample.txt", lineEnd));

        assertThat(file.unreadable()).isEmpty();
        assertThat(file.rows())
                .extracting(NavRow::schemeCode, NavRow::isinGrowth, NavRow::isinReinvestment, NavRow::name,
                        NavRow::nav, NavRow::date)
                .containsExactly(
                        tuple(900001, "INF000TEST01", null, "Sample Equity Fund",
                                new BigDecimal("12.21"), LocalDate.of(2026, 12, 21)),
                        tuple(900001, "INF000TEST01", null, "Sample Equity Fund",
                                new BigDecimal("12.34"), LocalDate.of(2026, 12, 22)),
                        tuple(900002, "INF000TEST02", "INF000TEST03", "Sample Equity Fund",
                                new BigDecimal("10.45"), LocalDate.of(2026, 12, 21)),
                        tuple(900002, "INF000TEST02", "INF000TEST03", "Sample Equity Fund",
                                new BigDecimal("10.5"), LocalDate.of(2026, 12, 22)),
                        tuple(900004, "INF000TEST04", null, "Example Liquid Fund",
                                new BigDecimal("0"), LocalDate.of(2026, 12, 21)),
                        tuple(900005, null, null, "Example Closed Fund",
                                new BigDecimal("1000"), LocalDate.of(2026, 12, 21)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-", "N.A.", "INF000TEST0", "INF000TEST012", "inf000test01", "INF000TEST0X"})
    void storesAnIsinThatIsNotIsinShapedAsMissing(String isin) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY,
                HISTORY_HEADER + "\n900001;Fund;;;" + isin + ";" + isin + ";1;21-Dec-2026\n");

        assertThat(file.unreadable()).isEmpty();
        assertThat(file.rows()).extracting(NavRow::isinGrowth, NavRow::isinReinvestment)
                .containsExactly(tuple(null, null));
    }

    @ParameterizedTest
    @CsvSource({"16., 16", "814., 814", ".1701, 0.1701"})
    void readsANavWithNothingOnOneSideOfThePoint(String nav, BigDecimal expected) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, HISTORY_HEADER + "\n900001;Fund;;;;;" + nav + ";21-Dec-2026\n");

        assertThat(file.unreadable()).isEmpty();
        assertThat(file.rows()).extracting(NavRow::nav).containsExactly(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "900001;Fund;;;;;1                          | WRONG_FIELD_COUNT",
        "900001;Fund;;;;;1;21-Dec-2026;extra        | WRONG_FIELD_COUNT",
        "abc;Fund;;;;;1;21-Dec-2026                 | BAD_SCHEME_CODE",
        "-5;Fund;;;;;1;21-Dec-2026                  | BAD_SCHEME_CODE",
        "99999999999;Fund;;;;;1;21-Dec-2026         | BAD_SCHEME_CODE",
        "900001;Fund;;;;;N.A.;21-Dec-2026           | BAD_NAV",
        "900001;Fund;;;;;;21-Dec-2026               | BAD_NAV",
        "900001;Fund;;;;;-1.5;21-Dec-2026           | BAD_NAV",
        "900001;Fund;;;;;1e5;21-Dec-2026            | BAD_NAV",
        "900001;Fund;;;;;1,000.5;21-Dec-2026        | BAD_NAV",
        "900001;Fund;;;;;.;21-Dec-2026              | BAD_NAV",
        "900001;Fund;;;;;..5;21-Dec-2026            | BAD_NAV",
        "900001;Fund;;;;;5..;21-Dec-2026            | BAD_NAV",
        "900001;Fund;;;;;1.2.;21-Dec-2026           | BAD_NAV",
        "900001;Fund;;;;;-16.;21-Dec-2026           | BAD_NAV",
        "900001;Fund;;;;;-.5;21-Dec-2026            | BAD_NAV",
        "900001;Fund;;;;;123456789012345678901;21-Dec-2026 | BAD_NAV",
        "900001;Fund;;;;;1;31-Feb-2026              | BAD_DATE",
        "900001;Fund;;;;;1;2026-12-21               | BAD_DATE",
        "900001;Fund;;;;;1;21-Foo-2026              | BAD_DATE",
        "900001;Fund;;;;;1;01-Jan-0000              | BAD_DATE",
    })
    void holdsARowItCannotRead(String line, HoldReason reason) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, HISTORY_HEADER + "\n" + line + "\n");

        assertThat(file.rows()).isEmpty();
        assertThat(file.unreadable())
                .extracting(HeldLine::lineNumber, HeldLine::rawLine, HeldLine::reason)
                .containsExactly(tuple(2, line, reason));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "900001;Fund;;;;;N.A.;21-Dec-2026",
        " 900001 ;Fund;;;;;; 21-Dec-2026 ",
        "900001;Fu;nd;;;;;1;21-Dec-2026",
        "900001;1;21-Dec-2026",
    })
    void keepsTheFundAndDateOfARowItCannotReadWhereBothCanBeRead(String line) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, HISTORY_HEADER + "\n" + line + "\n");

        assertThat(file.unreadable()).extracting(HeldLine::schemeCode, HeldLine::date)
                .containsExactly(tuple(900001, LocalDate.of(2026, 12, 21)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "abc;Fund;;;;;1;21-Dec-2026",
        "900001;Fund;;;;;N.A.;31-Feb-2026",
        "900001;Fund;;;;;1;2026-12-21",
        "900001;Fund;;;;;1",
        "abc;Fund;21-Dec-2026",
    })
    void tiesARowToNothingUnlessBothCanBeRead(String line) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, HISTORY_HEADER + "\n" + line + "\n");

        assertThat(file.unreadable()).extracting(HeldLine::schemeCode, HeldLine::date)
                .containsExactly(tuple(null, null));
    }

    @Test
    void givesEachRowTheLastHeadingAboveItAndPassesOverFundHouses() throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, String.join("\n", HISTORY_HEADER,
                row(1),
                "Open Ended Schemes(Equity Scheme - Large Cap Fund)",
                " ",
                "Sample Mutual Fund",
                row(2),
                "IL&FS Mutual Fund (IDF)",
                row(3),
                "Close Ended Schemes(Growth)",
                row(4),
                "Interval Fund Schemes(Income)",
                row(5)));

        assertThat(file.rows()).extracting(NavRow::schemeCode, NavRow::category).containsExactly(
                tuple(1, null),
                tuple(2, "Open Ended Schemes(Equity Scheme - Large Cap Fund)"),
                tuple(3, "Open Ended Schemes(Equity Scheme - Large Cap Fund)"),
                tuple(4, "Close Ended Schemes(Growth)"),
                tuple(5, "Interval Fund Schemes(Income)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Open Ended Schemes(Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic))",
        "Open Ended Schemes ( Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic) )",
        "  Open  Ended Schemes (Fund of Funds Scheme ( Domestic )  -  Fund of Funds Scheme (Domestic))  ",
    })
    void readsAHeadingTheSameWhateverItsSpacing(String heading) throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY, HISTORY_HEADER + "\n" + heading + "\n" + row(1) + "\n");

        assertThat(file.rows()).extracting(NavRow::category).containsExactly(
                "Open Ended Schemes(Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic))");
    }

    @ParameterizedTest
    @CsvSource({"latest-nav-sample.txt, LATEST", "history-nav-sample.txt, HISTORY"})
    void readsTheHeadingsOfBothLayoutsAlike(String name, NavLayout layout) throws IOException {
        ParsedNavFile file = parse(layout, fixture(name, "\r\n"));

        assertThat(file.rows()).extracting(NavRow::category).containsOnly(
                "Open Ended Schemes(Sample Category - Children\u2019s Fund)",
                "Open Ended Schemes(Sample Category - Debt Fund)");
    }

    @Test
    void limitsTheLengthOfAHeading() throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY,
                HISTORY_HEADER + "\nOpen Ended Schemes(" + "x".repeat(1_000) + ")\n" + row(1) + "\n");

        assertThat(file.rows().getFirst().category()).hasSize(200).startsWith("Open Ended Schemes(xxx");
    }

    @ParameterizedTest
    @EnumSource(NavLayout.class)
    void rejectsAFileWithoutItsOwnHeaderLine(NavLayout layout) {
        String otherHeader = layout == NavLayout.LATEST ? HISTORY_HEADER : LATEST_HEADER;

        for (String text : new String[] {"", otherHeader + "\n", "<html>error</html>\n"}) {
            assertThatThrownBy(() -> parse(layout, text))
                    .isInstanceOf(PermanentStepException.class)
                    .hasMessageContaining("header");
        }
    }

    @Test
    void ignoresAByteOrderMarkBeforeTheHeader() throws IOException {
        assertThat(parse(NavLayout.HISTORY, "\uFEFF" + HISTORY_HEADER + "\n").rows()).isEmpty();
    }

    @Test
    void replacesNulWhichTheDatabaseCannotKeep() throws IOException {
        ParsedNavFile file = parse(NavLayout.HISTORY,
                HISTORY_HEADER + "\n900001;Fu\0nd;;;;;1;21-Dec-2026\n");

        assertThat(file.rows().getFirst().name()).isEqualTo("Fu\uFFFDnd");
        assertThat(file.rows().getFirst().rawLine()).doesNotContain("\0");
    }

    private static String row(int schemeCode) {
        return schemeCode + ";Fund;;;;;1;21-Dec-2026";
    }

    private static ParsedNavFile parse(NavLayout layout, String text) throws IOException {
        return NavParser.parse(layout, new StringReader(text));
    }

    /** Git may check the fixtures out with either line end, so both are made here. */
    private static String fixture(String name, String lineEnd) throws IOException {
        return Files.readString(Path.of("src/test/resources/marketdata/nav", name), StandardCharsets.UTF_8)
                .replace("\r\n", "\n")
                .replace("\n", lineEnd);
    }
}
