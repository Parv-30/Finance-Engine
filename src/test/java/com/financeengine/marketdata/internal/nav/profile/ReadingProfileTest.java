package com.financeengine.marketdata.internal.nav.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class ReadingProfileTest {

    private static final String LATEST_HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final String HISTORY_HEADER = "Scheme Code;Scheme Name;Plan;Option;"
            + "ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;Net Asset Value;Date";
    /** NAV, date and code lead, and there is a column that no field uses. */
    private static final String NEW_HEADER = "NAV,As On,Code,Fund,Plan,Option,ISIN,ISIN 2,Extra";
    private static final ReadingProfile.Columns NEW_COLUMNS =
            new ReadingProfile.Columns(3, 7, 8, 4, 5, 6, 1, 2);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 21);

    private static ReadingProfile profile(NavLayout layout) {
        return new ReadingProfile(layout, NEW_HEADER, Separator.COMMA, NavDateFormat.ISO, NEW_COLUMNS);
    }

    private static ReadingProfile datesOnly(NavLayout layout, String header) {
        ReadingProfile.Columns columns = layout == NavLayout.LATEST
                ? new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8)
                : new ReadingProfile.Columns(1, 5, 6, 2, 3, 4, 7, 8);
        return new ReadingProfile(layout, header, Separator.SEMICOLON, NavDateFormat.ISO, columns);
    }

    private static ParsedNavFile parse(ReadingProfile profile, String... lines) throws IOException {
        return NavParser.parse(profile.layout(), profile.convert(new StringReader(String.join("\n", lines))));
    }

    @ParameterizedTest
    @EnumSource(NavLayout.class)
    void knowsEachBuiltInLayoutAsTheParserReadsIt(NavLayout layout) throws IOException {
        BuiltInLayout builtIn = BuiltInLayout.of(layout);
        String[] fields = new String[8];
        ReadingProfile.Columns at = builtIn.columns();
        fields[at.schemeCode() - 1] = "900001";
        fields[at.isinGrowth() - 1] = "INF000000011";
        fields[at.isinReinvestment() - 1] = "INF000000029";
        fields[at.name() - 1] = "A Fund";
        fields[at.plan() - 1] = "Direct";
        fields[at.option() - 1] = "Growth";
        fields[at.nav() - 1] = "5";
        fields[at.date() - 1] = "21-Dec-2026";
        String line = String.join(";", fields);

        ParsedNavFile parsed = NavParser.parse(layout, new StringReader(builtIn.header() + "\n" + line));

        assertThat(parsed.rows()).containsExactly(new NavRow(2, line, 900001, "INF000000011", "INF000000029",
                "A Fund", "Direct", "Growth", new BigDecimal("5"), DAY));
    }

    @ParameterizedTest
    @EnumSource(NavLayout.class)
    void readsEveryFieldFromItsColumn(NavLayout layout) throws IOException {
        ParsedNavFile parsed = parse(profile(layout), NEW_HEADER,
                "10.50,2026-12-21,900001,A Fund,Direct,Growth,INF000000011,INF000000029,x");

        assertThat(parsed.unreadable()).isEmpty();
        NavRow row = parsed.rows().getFirst();
        assertThat(row.schemeCode()).isEqualTo(900001);
        assertThat(row.isinGrowth()).isEqualTo("INF000000011");
        assertThat(row.isinReinvestment()).isEqualTo("INF000000029");
        assertThat(row.name()).isEqualTo("A Fund");
        assertThat(row.plan()).isEqualTo("Direct");
        assertThat(row.option()).isEqualTo("Growth");
        assertThat(row.nav()).isEqualTo(new BigDecimal("10.50"));
        assertThat(row.date()).isEqualTo(DAY);
    }

    @Test
    void keepsLineNumbersAndCategoriesThroughBlankAndHeadingLines() throws IOException {
        ParsedNavFile parsed = parse(profile(NavLayout.LATEST), "\uFEFF" + NEW_HEADER, "",
                "Open Ended Schemes(Debt Scheme - Banking, PSU Fund)\r", "", "A Mutual Fund", "",
                "5,2026-12-21,900001,A,,,,,");

        assertThat(parsed.unreadable()).isEmpty();
        assertThat(parsed.rows()).singleElement().satisfies(row -> {
            assertThat(row.lineNumber()).isEqualTo(7);
            assertThat(row.category()).isEqualTo("Open Ended Schemes(Debt Scheme - Banking, PSU Fund)");
        });
    }

    @Test
    void aHeldRowReadsAgainAsTheRowItWas() throws IOException {
        ParsedNavFile parsed = parse(profile(NavLayout.HISTORY), NEW_HEADER,
                "5,2026-12-21,900001,A,P,O,,,", "N.A.,2026-12-21,900002,B,P,O,,,");

        NavRow row = parsed.rows().getFirst();
        assertThat(NavParser.row(NavLayout.HISTORY, row.lineNumber(), row.rawLine())).contains(row);
        HeldLine held = parsed.unreadable().getFirst();
        assertThat(held.lineNumber()).isEqualTo(3);
        assertThat(held.reason()).isEqualTo(HoldReason.BAD_NAV);
        assertThat(held.schemeCode()).isEqualTo(900002);
        assertThat(held.date()).isEqualTo(DAY);
    }

    // A held row with its fund and date is what stops a purchase taking a later day's price.
    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {
            "5,2026-12-21,900001,A, with a comma,P,O,,,",
            "5,2026-12-21,900001",
            "5, 2026-12-21 , 900001 ,A,P,O",
            "5,21-Dec-2026,900001,A"})
    void holdsALineOfAnotherLengthUnderItsFundAndDate(String line) throws IOException {
        assertHeld(parse(profile(NavLayout.HISTORY), NEW_HEADER, line), 900001, DAY);
    }

    // Eight fields of a nine column file would otherwise be read in the built-in order.
    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {
            "900001,A,P,O,,,5,21-Dec-2026",
            "900001;A;P;O;;;5;21-Dec-2026,x",
            "900001;A;P;O;;;5;21-Dec-2026",
            "5,2026-12-21",
            "5,junk,900001,A",
            "5,2026-12-21,A,900001"})
    void holdsALineWhoseColumnsDoNotSayBothWithoutAKey(String line) throws IOException {
        assertHeld(parse(profile(NavLayout.HISTORY), NEW_HEADER, line), null, null);
    }

    // A comma in a name moves what follows it, but the last column is still the last field.
    @Test
    void takesADateInTheLastColumnFromTheLastField() throws IOException {
        String header = "Code,Name,Plan,Option,ISIN,ISIN 2,NAV,Date";
        ReadingProfile profile = new ReadingProfile(NavLayout.LATEST, header, Separator.COMMA, NavDateFormat.ISO,
                new ReadingProfile.Columns(1, 5, 6, 2, 3, 4, 7, 8));

        assertHeld(parse(profile, header, "900001,A, B,P,O,,,5,2026-12-21"), 900001, DAY);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {
            "900001;A;P;O;;5;2026-12-21",
            "900001;A;P;O;;;x;5;2026-12-21",
            "900001;A;P;2026-12-21",
            "900001;A;P;O;;5;21-Dec-2026"})
    void aDateOnlyProfileKeepsTheFundAndDateOfALineOfAnotherLength(String line) throws IOException {
        assertHeld(parse(datesOnly(NavLayout.LATEST, LATEST_HEADER), LATEST_HEADER, line), 900001, DAY);
        assertHeld(parse(datesOnly(NavLayout.HISTORY, HISTORY_HEADER), HISTORY_HEADER, line), 900001, DAY);
    }

    // Never eight fields, so neither a load nor the owner can take a price from it.
    private static void assertHeld(ParsedNavFile parsed, Integer schemeCode, LocalDate date) {
        assertThat(parsed.rows()).isEmpty();
        assertThat(parsed.unreadable()).singleElement().satisfies(held -> {
            assertThat(held.reason()).isEqualTo(HoldReason.WRONG_FIELD_COUNT);
            assertThat(held.schemeCode()).isEqualTo(schemeCode);
            assertThat(held.date()).isEqualTo(date);
            assertThat(held.rawLine().split(";", -1).length).isNotEqualTo(8);
            assertThat(NavParser.row(parsed.layout(), held.lineNumber(), held.rawLine())).isEmpty();
        });
    }

    @Test
    void holdsAValueThatContainsTheBuiltInSeparator() throws IOException {
        ParsedNavFile parsed = parse(profile(NavLayout.LATEST), NEW_HEADER, "5,2026-12-21,900001,A;B,P,O,,,");

        assertThat(parsed.rows()).isEmpty();
        assertThat(parsed.unreadable()).singleElement().satisfies(held -> {
            assertThat(held.reason()).isEqualTo(HoldReason.WRONG_FIELD_COUNT);
            assertThat(held.schemeCode()).isEqualTo(900001);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "DD_MMM_YYYY, 21-Dec-2026",
            "DD_MMM_YYYY_SLASH, 21/Dec/2026",
            "DD_MMM_YYYY_SPACE, 21 Dec 2026",
            "DD_MM_YYYY_DASH, 21-12-2026",
            "DD_MM_YYYY_SLASH, 21/12/2026",
            "DD_MM_YYYY_DOT, 21.12.2026",
            "ISO, 2026-12-21",
            "YYYY_MM_DD_SLASH, 2026/12/21"})
    void readsEachDateFormat(NavDateFormat format, String date) throws IOException {
        ReadingProfile profile = new ReadingProfile(
                NavLayout.LATEST, NEW_HEADER, Separator.COMMA, format, NEW_COLUMNS);

        ParsedNavFile parsed = parse(profile, NEW_HEADER, "5, " + date + " ,900001,A,P,O,,,");

        assertThat(parsed.rows()).singleElement().extracting(NavRow::date).isEqualTo(DAY);
    }

    @ParameterizedTest
    @CsvSource({"31-02-2026", "1-12-2026", "12-21-2026", "21-12-26", "+2026-12-21"})
    void holdsADateThatIsNotOfTheFormat(String date) throws IOException {
        ReadingProfile profile = new ReadingProfile(
                NavLayout.LATEST, NEW_HEADER, Separator.COMMA, NavDateFormat.DD_MM_YYYY_DASH, NEW_COLUMNS);

        ParsedNavFile parsed = parse(profile, NEW_HEADER, "5," + date + ",900001,A,P,O,,,");

        assertThat(parsed.unreadable()).singleElement().extracting(HeldLine::reason).isEqualTo(HoldReason.BAD_DATE);
    }

    @ParameterizedTest
    @CsvSource({"SEMICOLON", "COMMA", "PIPE", "TAB"})
    void readsEachSeparator(Separator separator) throws IOException {
        String mark = String.valueOf(separator.mark());
        String header = String.join(mark, "a", "b", "c", "d", "e", "f", "g", "h");
        ReadingProfile profile = new ReadingProfile(NavLayout.LATEST, header, separator, NavDateFormat.ISO,
                new ReadingProfile.Columns(8, 7, 6, 5, 4, 3, 2, 1));

        ParsedNavFile parsed = parse(profile, header,
                String.join(mark, "2026-12-21", "5", "O", "P", "A", "", "", "900001"));

        assertThat(parsed.rows()).singleElement().extracting(NavRow::schemeCode).isEqualTo(900001);
    }

    @ParameterizedTest
    @EnumSource(NavLayout.class)
    void aDateOnlyProfileForTheBuiltInHeaderReadsFilesOfTheNewFormatOnly(NavLayout layout) throws IOException {
        String header = layout == NavLayout.LATEST ? LATEST_HEADER : HISTORY_HEADER;
        ReadingProfile profile = datesOnly(layout, header);

        assertThat(profile.appliesTo(lines("Open Ended Schemes(X)", "900001;;;;;;5;2026-12-21"))).isTrue();
        assertThat(profile.appliesTo(lines("900001;;;;;;5;21-Dec-2026", "900001;;;;;;5;2026-12-20"))).isFalse();
        // A row whose date reads neither way counts for nothing.
        assertThat(profile.appliesTo(lines("900001;;;;;;5;junk", "900001;;;;;;5;2026-12-21"))).isTrue();
        assertThat(profile.appliesTo(lines("900001;;;;;;5;junk", "900001;;;;;;5;21-Dec-2026"))).isFalse();
        assertThat(profile.appliesTo(lines())).isFalse();
        // One damaged first row does not make an old file a new one.
        assertThat(profile.appliesTo(lines("900001;;;;;;5;2026-12-21", "900001;;;;;;5;21-Dec-2026",
                "900001;;;;;;5;20-Dec-2026"))).isFalse();
    }

    @Test
    void aProfileForANewHeaderAlwaysApplies() throws IOException {
        assertThat(profile(NavLayout.LATEST).appliesTo(lines("anything"))).isTrue();
    }

    @Test
    void refusesToConvertAFileWithAnotherHeader() {
        assertThatThrownBy(() -> parse(profile(NavLayout.LATEST), "other", "5"))
                .isInstanceOf(PermanentStepException.class);
    }

    @Test
    void refusesAProfileThatWouldChangeHowTheBuiltInLayoutIsRead() {
        ReadingProfile.Columns builtIn = new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8);
        ReadingProfile.Columns swapped = new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 8, 7);

        assertThatThrownBy(() -> new ReadingProfile(NavLayout.LATEST, LATEST_HEADER, Separator.SEMICOLON,
                NavDateFormat.DD_MMM_YYYY, builtIn)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadingProfile(NavLayout.LATEST, LATEST_HEADER, Separator.SEMICOLON,
                NavDateFormat.ISO, swapped)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"0, 2", "10, 2", "2, 2"})
    void refusesColumnsOutsideTheHeaderOrUsedTwice(int schemeCode, int isinGrowth) {
        ReadingProfile.Columns columns = new ReadingProfile.Columns(schemeCode, isinGrowth, 8, 4, 5, 6, 1, 3);

        assertThatThrownBy(() -> new ReadingProfile(
                NavLayout.LATEST, NEW_HEADER, Separator.COMMA, NavDateFormat.ISO, columns))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {"''", "'a,b,c,d,e,f,g,h\n'", "'a,b,c,d,e,f,g,h\u0000'"})
    void refusesAHeaderThatIsNotOneStorableLine(String header) {
        assertThatThrownBy(() -> new ReadingProfile(
                NavLayout.LATEST, header, Separator.COMMA, NavDateFormat.ISO,
                new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static BufferedReader lines(String... lines) {
        return new BufferedReader(new StringReader(String.join("\n", lines)));
    }
}
