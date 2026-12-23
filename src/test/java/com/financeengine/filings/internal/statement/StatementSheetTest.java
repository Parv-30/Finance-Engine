package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class StatementSheetTest {

    private static final String HEADER =
            "isin,period_end,basis,audited,unit_scale,item,value,page,document_sha256,published_on";
    private static final String SHA = "a".repeat(64);
    private static final String LINE =
            "XX0000000001,2026-03-31,CONSOLIDATED,true,10000000,revenue,1331,10," + SHA + ",";

    @Test
    void readsOneStatementForEachPeriodInTheOrderOfTheFile() throws IOException {
        List<SheetStatement> statements = fixture("general-example.csv");

        assertThat(statements).extracting(SheetStatement::periodEnd).containsExactly(
                LocalDate.of(2023, 3, 31), LocalDate.of(2025, 3, 31), LocalDate.of(2026, 3, 31));
        SheetStatement latest = statements.get(2);
        assertThat(latest.isin()).isEqualTo("XX0000000001");
        assertThat(latest.basis()).isEqualTo(Basis.CONSOLIDATED);
        assertThat(latest.audited()).isTrue();
        assertThat(latest.unitScale()).isEqualByComparingTo("10000000");
        assertThat(latest.documentSha256()).endsWith("2").hasSize(64);
        assertThat(latest.publishedOn()).isNull();
        assertThat(latest.figures().get(Item.TAX))
                .isEqualTo(new SheetFigure(new BigDecimal("70.2"), 14));
    }

    @Test
    void anAbsentItemIsUnknownAndAZeroIsAFigure() throws IOException {
        SheetStatement first = fixture("general-example.csv").get(0);

        assertThat(first.figures()).doesNotContainKey(Item.EPS_BASIC);
        assertThat(first.figures().get(Item.OTHER_INCOME).value()).isEqualByComparingTo("0");
        assertThat(first.amounts().values()).doesNotContainKey(Item.EPS_BASIC);
    }

    @Test
    void readsUnknownAuditAPublicationDateAByteOrderMarkAndCrlf() {
        String line = LINE.replace(",true,", ",unknown,") + "2026-05-20";

        SheetStatement statement = read('\uFEFF' + HEADER + "\r\n" + line + "\r\n\r\n").get(0);

        assertThat(statement.audited()).isNull();
        assertThat(statement.publishedOn()).isEqualTo(LocalDate.of(2026, 5, 20));
    }

    @Test
    void readsFalseAuditAndANegativeValue() {
        String line = LINE.replace(",true,", ",false,").replace(",1331,", ",-12.50,");

        SheetStatement statement = read(HEADER + "\n" + line).get(0);

        assertThat(statement.audited()).isFalse();
        assertThat(statement.figures().get(Item.REVENUE).value()).isEqualByComparingTo("-12.5");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-31", "2026-03-30"})
    void aPublicationDateOnOrBeforeThePeriodEndIsRejected(String date) {
        assertThat(problems(HEADER + "\n" + LINE + date))
                .containsExactly("line 2: published_on is not after period_end");
    }

    @Test
    void theDayAfterThePeriodEndIsAPublicationDate() {
        assertThat(read(HEADER + "\n" + LINE + "2026-04-01").get(0).publishedOn())
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @ParameterizedTest
    @CsvSource({"TRUE,true", "True,true", "FALSE,false", "fAlSe,false", "UNKNOWN,", "Unknown,"})
    void auditedIsReadInAnyLetterCase(String written, Boolean audited) {
        String line = LINE.replace(",true,", "," + written + ",");

        assertThat(read(HEADER + "\n" + line).get(0).audited()).isEqualTo(audited);
    }

    @Test
    void theUnitScaleGoesUpToAThousandMillion() {
        assertThat(read(HEADER + "\n" + LINE.replace(",10000000,", ",1000000000,")).get(0).unitScale())
                .isEqualByComparingTo("1000000000");
        assertThat(problems(HEADER + "\n" + LINE.replace(",10000000,", ",10000000000,")))
                .containsExactly("line 2: unit_scale is not a power of ten up to 1000000000");
    }

    @Test
    void rejectsTheFixtureWithAnUnreadableLineWhole() {
        SheetRejectedException rejected = catchThrowableOfType(
                SheetRejectedException.class, () -> fixture("unreadable-line.csv"));

        assertThat(rejected.problems()).containsExactly("line 2: value is not a plain decimal");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            XX0000000001 | xx0000000001 | isin
            2026-03-31 | 31-03-2026 | period_end
            2026-03-31 | 2026-02-30 | period_end
            CONSOLIDATED | consolidated | basis
            ,true, | ,, | audited
            ,true, | ,yes, | audited
            ,10000000, | ,1E+07, | unit_scale
            ,10000000, | ,2, | unit_scale
            ,10000000, | ,0, | unit_scale
            ,revenue, | ,sales, | item
            ,1331, | ,, | value
            ,1331, | ,1e3, | value
            ,1331, | ,+1331, | value
            ,1331, | , 1331, | value
            ,1331, | ,123456789012345678901, | value
            ,10, | ,0, | page
            ,10, | ,, | page
            ,10, | ,1234567, | page
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa | abc | document_sha256
            """)
    void rejectsABadField(String good, String bad, String field) {
        assertThat(problems(HEADER + "\n" + LINE.replace(good, bad)))
                .singleElement().asString().startsWith("line 2: " + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "1.5"})
    void aShareCountIsAWholeNumberOfZeroOrMore(String count) {
        String line = LINE.replace(",revenue,1331,", ",shares_outstanding," + count + ",");

        assertThat(problems(HEADER + "\n" + line)).containsExactly("line 2: value is not a whole count");
    }

    @Test
    void rejectsABadPublicationDateAWrongFieldCountAndQuotes() {
        assertThat(problems(HEADER + "\n" + LINE + "soon"))
                .containsExactly("line 2: published_on is not a date as yyyy-mm-dd");
        assertThat(problems(HEADER + "\n" + LINE + ",extra"))
                .containsExactly("line 2: wrong field count");
        assertThat(problems(HEADER + "\n" + LINE.replace(",1331,", ",\"1331\",")))
                .containsExactly("line 2: value is not a plain decimal");
    }

    @Test
    void rejectsAnItemGivenTwiceForOneStatement() {
        assertThat(problems(HEADER + "\n" + LINE + "\n" + LINE))
                .containsExactly("line 3: item is given twice for this statement");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ,true, | ,unknown,
            ,10000000, | ,100000,
            aaaaaaaa, | aaaaaaab,
            """)
    void rejectsLinesOfOneStatementThatDisagree(String good, String other) {
        String second = LINE.replace(",revenue,", ",tax,").replace(good, other);

        assertThat(problems(HEADER + "\n" + LINE + "\n" + second))
                .singleElement().asString().startsWith("line 3: differs from the statement's first line");
    }

    @Test
    void standaloneAndConsolidatedAreSeparateStatements() {
        String standalone = LINE.replace("CONSOLIDATED", "STANDALONE");

        assertThat(read(HEADER + "\n" + LINE + "\n" + standalone)).hasSize(2);
    }

    @Test
    void theHeaderMustBeExact() {
        assertThat(problems("")).containsExactly("line 1: not the sheet header");
        assertThat(problems(HEADER + ",note\n" + LINE)).containsExactly("line 1: not the sheet header");
    }

    @Test
    void rejectsAFileWithNoFigures() {
        assertThat(problems(HEADER + "\n")).containsExactly("the file has no figures");
    }

    @Test
    void rejectsBytesThatAreNotUtf8() {
        byte[] bytes = (HEADER + "\n" + LINE).getBytes(StandardCharsets.UTF_8);
        bytes[bytes.length - 2] = (byte) 0xFF;

        SheetRejectedException rejected = catchThrowableOfType(SheetRejectedException.class,
                () -> StatementSheet.read(new ByteArrayInputStream(bytes)));

        assertThat(rejected.problems()).containsExactly("the file is not UTF-8 text");
    }

    @Test
    void rejectsAnOversizeFileWithoutReadingAllOfIt() {
        InputStream endless = new InputStream() {
            @Override
            public int read() {
                return 'a';
            }
        };

        SheetRejectedException rejected = catchThrowableOfType(
                SheetRejectedException.class, () -> StatementSheet.read(endless));

        assertThat(rejected.problems()).containsExactly("the file is larger than 1048576 bytes");
    }

    @Test
    void listsNoMoreThanTwentyProblems() {
        assertThat(problems(HEADER + "\n" + "x\n".repeat(100))).hasSize(20);
    }

    private static List<String> problems(String text) {
        return catchThrowableOfType(SheetRejectedException.class, () -> read(text)).problems();
    }

    private static List<SheetStatement> read(String text) {
        try {
            return StatementSheet.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<SheetStatement> fixture(String name) throws IOException {
        try (InputStream file = StatementSheetTest.class.getResourceAsStream("/filings/sheet/" + name)) {
            return StatementSheet.read(file);
        }
    }
}
