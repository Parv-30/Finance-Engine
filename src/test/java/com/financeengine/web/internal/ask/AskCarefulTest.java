package com.financeengine.web.internal.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.NoReturnReason;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.research.api.Explanation;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** When unsure, Ask offers a choice or says what is missing. */
class AskCarefulTest {

    private final MadeUpData data = new MadeUpData();
    private final AnnotationConfigApplicationContext context = data.context();
    private final AskService ask = context.getBean(AskService.class);

    @AfterEach
    void stop() {
        context.close();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            State Bank of India | profit of Bank of India
            State Bank of India | profit of India
            State Bank of India | profit of State
            Zeta Motors Limited | risks of Zeta
            Zeta Motors Limited | how is Motors
            """)
    void aPartOfANameThatIsNotClearlyTheCompanyIsOnlyOffered(String followed, String question) {
        follow(followed);

        Answer answer = ask.answer(question);

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.choices()).extracting(Answer.Choice::label).containsExactly(followed);
        verifyNoInteractions(data.financials, data.scores, data.notes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"profit of State Bank of India", "profit of State Bank"})
    void theWholeNameOrItsLeadingWordsAreTheCompany(String question) {
        UUID id = follow("State Bank of India");

        ask.answer(question);

        verify(data.financials).hasHeld(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"profit of Alpha Steel", "debt of Alpha Steel", "risks of Alpha Steel",
            "how is Alpha Steel", "share price of Alpha Steel"})
    void everyLineSaysWhichCompanyItIsAbout(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.lines()).isNotEmpty().allSatisfy(line -> {
            if (line.writtenBy() == Answer.WrittenBy.CODE) {
                assertThat(line.text()).contains("Alpha Steel Limited");
            } else {
                assertThat(line.sources()).allSatisfy(n -> assertThat(answer.sources().get(n - 1).label()
                        + line.text()).contains("Alpha Steel Limited"));
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"How much have I invested in Alpha Steel?", "my investment in gamma flexi cap fund",
            "my sip in Zeta", "my investment in fund 100001", "my debt funds"})
    void aQuestionNamingSomethingDoesNotGetTheTotals(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.topic()).isEqualTo(Answer.Topic.MY_INVESTMENTS);
        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).singleElement()
                .satisfies(missing -> assertThat(missing.href()).isEqualTo("#/investments"));
        assertThat(answer.choices()).singleElement()
                .satisfies(choice -> assertThat(ask.answer(choice.question()).lines()).isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"nav of gamma all cap fund direct", "nav of delta and liquid fund",
            "nav of liquid delta fund", "nav of delta fund"})
    void aFundMatchThatDroppedOrMovedWordsIsOnlyOffered(String question) {
        doAnswer(call -> {
            String text = call.getArgument(0);
            return text.contains(" ") ? List.of() : List.of(MadeUpData.LIQUID);
        }).when(data.navs).search(any(), anyInt());

        Answer answer = ask.answer(question);

        assertThat(answer.lines()).isEmpty();
        // "all" is not in the stored name, so that one matches nothing.
        if (!question.contains(" all ") && !question.contains(" and ")) {
            assertThat(answer.choices()).extracting(Answer.Choice::question).containsExactly("NAV of fund 100003");
        }
        verify(data.navs, never()).latest(anyInt());
    }

    @Test
    void anAmpersandInTheStoredNameIsNotADroppedWord() {
        Scheme mixed = new Scheme(100004, "Delta Large & Mid Cap Fund", null, null, null);
        doAnswer(call -> {
            String text = call.getArgument(0);
            return text.contains(" ") ? List.of() : List.of(mixed);
        }).when(data.navs).search(any(), anyInt());

        ask.answer("nav of delta large and mid cap fund");

        verify(data.navs).latest(100004);
    }

    @ParameterizedTest
    @ValueSource(strings = {"current assets of Alpha Steel", "price to earnings of Alpha Steel",
            "what is the P/E of Alpha Steel", "net debt of Alpha Steel"})
    void aFigureAskDoesNotHaveIsSaidNotToBeAvailable(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).singleElement()
                .satisfies(missing -> assertThat(missing.text()).contains("cannot show"));
    }

    @Test
    void anUnavailableFigureStaysUnavailableAfterChoosingTheCompany() {
        Answer.Choice choice = ask.answer("current assets").choices().stream()
                .filter(one -> one.label().equals("Alpha Steel Limited")).findFirst().orElseThrow();

        assertThat(ask.answer(choice.question()).lines()).isEmpty();
    }

    @Test
    void theExplanationKeepsItsOwnDate() {
        LocalDate written = LocalDate.of(2026, 1, 15);
        when(data.explanations.latest(MadeUpData.STEEL)).thenReturn(Optional.of(new Explanation(MadeUpData.STEEL,
                written, "Made-up words.", "model", Instant.parse("2026-01-15T00:00:00Z"), true)));

        Answer answer = ask.answer("how is Alpha Steel");

        Answer.Line words = answer.lines().stream()
                .filter(line -> line.writtenBy() == Answer.WrittenBy.AI).findFirst().orElseThrow();
        assertThat(answer.sources().get(words.sources().getFirst() - 1).asOf()).isEqualTo(written);
    }

    @Test
    void aFundWithoutAPriceDateCitesNoNav() {
        BigDecimal zero = BigDecimal.ZERO;
        Figures figures = new Figures(zero, zero, zero, zero, null, false, zero, NoReturnReason.NOTHING_COUNTED);
        when(data.portfolio.summary()).thenReturn(new PortfolioSummary(
                List.of(new FundSummary(100001, zero, null, figures, List.of())), figures));

        assertThat(ask.answer("my investments").sources()).extracting(Answer.Source::kind)
                .containsOnly(Answer.Kind.OWN_ENTRIES);
    }

    @ParameterizedTest
    @ValueSource(strings = {"my gain today", "what is my loss today", "how much have I invested this year",
            "my return recently", "how are my investments doing this month", "my profit last week",
            "how much did I invest in 2025", "what was my portfolio worth last year",
            "my portfolio value and gain today", "how much have I made since January",
            "my returns over the past 3 months", "what did I put in yesterday"})
    void totalsSinceTheFirstEntryAreNotPassedOffAsAPeriods(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.topic()).isEqualTo(Answer.Topic.MY_INVESTMENTS);
        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).singleElement()
                .satisfies(missing -> assertThat(missing.text()).contains("since your first entry"));
        assertThat(answer.choices()).singleElement()
                .satisfies(choice -> assertThat(ask.answer(choice.question()).lines()).isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"What is my portfolio worth today?", "what is the value of my investments now",
            "what is my total gain", "what is my yearly return"})
    void theCurrentValueAndTheAllTimeTotalsAreStillAnswered(String question) {
        assertThat(ask.answer(question).lines()).extracting(Answer.Line::value).contains("1100.00");
    }

    @Test
    void aYearlyReturnThatCannotBeGivenIsSaidToBeMissing() {
        BigDecimal ten = BigDecimal.TEN;
        Figures figures = new Figures(ten, BigDecimal.ZERO, ten, BigDecimal.ZERO, null, false, BigDecimal.ZERO,
                NoReturnReason.SAME_DAY);
        when(data.portfolio.summary()).thenReturn(new PortfolioSummary(
                List.of(new FundSummary(100001, ten, null, figures, List.of())), figures));

        assertThat(ask.answer("what is my yearly return").missing()).extracting(Answer.Missing::text)
                .anySatisfy(text -> assertThat(text).contains("yearly return"));
    }

    @Test
    void totalsBuiltOnASellOfMoreUnitsThanHeldAreFlagged() {
        BigDecimal ten = BigDecimal.TEN;
        Figures figures = new Figures(ten, ten, ten, ten, ten, false, BigDecimal.ZERO, null);
        when(data.portfolio.summary()).thenReturn(new PortfolioSummary(
                List.of(new FundSummary(100001, ten, null, figures, List.of(UUID.randomUUID()))), figures));

        assertThat(ask.answer("my investments").missing()).extracting(Answer.Missing::text)
                .anySatisfy(text -> assertThat(text).contains("more units than"));
    }

    @Test
    void aYearIsNotASchemeCode() {
        ask.answer("nav of delta fund 2025");

        verify(data.navs, never()).scheme(2025);
    }

    private UUID follow(String name) {
        UUID id = UUID.randomUUID();
        Company company = new Company(id, name, Industry.GENERAL, ListingStatus.LISTED, List.of("XZ1"));
        doReturn(List.of(company)).when(data.companies).all();
        return id;
    }
}
