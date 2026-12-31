package com.financeengine.web.internal.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.financeengine.research.api.ScreeningUnavailableException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** A fixed set of questions on made-up data. */
class AskServiceTest {

    private final MadeUpData data = new MadeUpData();
    private final AnnotationConfigApplicationContext context = data.context();
    private final AskService ask = context.getBean(AskService.class);

    @AfterEach
    void stop() {
        context.close();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            How is Alpha Steel?                      | COMPANY_OVERVIEW
            overview of alpha steel limited          | COMPANY_OVERVIEW
            What is Alpha Steel's score?             | COMPANY_OVERVIEW
            What is the profit of Alpha Steel?       | COMPANY_FIGURE
            sales of Alpha Steel                     | COMPANY_FIGURE
            How much debt does Alpha Steel have?     | COMPANY_FIGURE
            total assets of Alpha Steel              | COMPANY_FIGURE
            share price of Alpha Steel               | SHARE_PRICE
            price of Alpha Steel                     | SHARE_PRICE
            What are the risks of Alpha Steel?       | COMPANY_RISKS
            Any court cases against Alpha Steel?     | COMPANY_RISKS
            auditor remarks for Alpha Steel          | COMPANY_RISKS
            NAV of fund 100001                       | FUND
            nav of gamma flexi cap fund direct       | FUND
            What is the rank of fund 100001?         | FUND
            top flexi cap funds                      | TOP_FUNDS
            best equity funds                        | TOP_FUNDS
            How are my investments doing?            | MY_INVESTMENTS
            How much have I invested?                | MY_INVESTMENTS
            my portfolio                             | MY_INVESTMENTS
            What is P/E?                             | GLOSSARY
            what is a SIP                            | GLOSSARY
            explain NAV                              | GLOSSARY
            what does XIRR mean                      | GLOSSARY
            What is debt?                            | GLOSSARY
            Is the data up to date?                  | DATA_STATUS
            how old is the data                      | DATA_STATUS
            """)
    void answersWithASourceOnEveryLine(String question, Answer.Topic topic) {
        Answer answer = ask.answer(question);

        assertThat(answer.topic()).isEqualTo(topic);
        assertThat(answer.lines()).isNotEmpty().allSatisfy(line -> assertThat(line.sources()).isNotEmpty()
                .allSatisfy(n -> assertThat(answer.sources()).anyMatch(source -> source.n() == n)));
        assertThat(answer.sources()).allSatisfy(source -> {
            assertThat(source.label()).isNotBlank();
            if (source.kind() != Answer.Kind.GLOSSARY) {
                assertThat(source.href()).matches("(#/|/api/v1/).*");
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"What will the weather be tomorrow?", "hello", "???", "buy or sell"})
    void anUnknownQuestionGivesNoLinesButSomethingToClick(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.topic()).isEqualTo(Answer.Topic.UNKNOWN);
        assertThat(answer.lines()).isEmpty();
        assertThat(answer.choices()).isNotEmpty()
                .allSatisfy(choice -> assertThat(ask.answer(choice.question()).topic())
                        .isNotEqualTo(Answer.Topic.UNKNOWN));
    }

    @Test
    void aFigureIsTheModulesOwnAndCitesItsPage() {
        Answer answer = ask.answer("profit of Alpha Steel");

        assertThat(answer.lines()).singleElement().satisfies(line -> {
            assertThat(line.text()).contains("Profit after tax", "2026-03-31");
            assertThat(line.value()).isEqualTo("12340000000");
            assertThat(line.unit()).isEqualTo("INR");
            assertThat(line.writtenBy()).isEqualTo(Answer.WrittenBy.CODE);
        });
        assertThat(answer.sources()).singleElement().satisfies(source -> {
            assertThat(source.kind()).isEqualTo(Answer.Kind.STATEMENT_PAGE);
            assertThat(source.href()).isEqualTo("/api/v1/documents/" + MadeUpData.DOCUMENT + "/pages/142/image");
        });
    }

    @Test
    void aFigureFromXbrlCitesItsTag() {
        Answer answer = ask.answer("sales of Alpha Steel");

        assertThat(answer.sources()).singleElement().satisfies(source -> {
            assertThat(source.kind()).isEqualTo(Answer.Kind.STATEMENT_TAG);
            assertThat(source.label()).contains("Revenue");
        });
    }

    @Test
    void debtIsShownInItsPartsAndNeverAddedUp() {
        Answer answer = ask.answer("debt of Alpha Steel");

        assertThat(answer.lines()).extracting(Answer.Line::value).containsExactly("700");
        assertThat(answer.missing()).anySatisfy(missing -> assertThat(missing.text()).contains("Short-term"));
    }

    @Test
    void theOverviewShowsTheScoreTheWarningsAndTheStoredExplanationLabelledAsAi() {
        Answer answer = ask.answer("How is Alpha Steel?");

        assertThat(answer.lines()).extracting(Answer.Line::value).contains("61.50", "75.00", "345.60");
        assertThat(answer.lines()).anyMatch(line -> line.text().contains("debt is high"));
        assertThat(answer.lines()).filteredOn(line -> line.writtenBy() == Answer.WrittenBy.AI)
                .extracting(Answer.Line::text).containsExactly("Made-up words about the company.");
        assertThat(answer.sources()).extracting(Answer.Source::kind)
                .contains(Answer.Kind.SCORECARD, Answer.Kind.PRICE, Answer.Kind.STATEMENT_PAGE);
    }

    @Test
    void aMissingScoreIsSaid() {
        when(data.scores.score(any(), any())).thenThrow(new ScreeningUnavailableException());
        when(data.explanations.latest(any())).thenReturn(Optional.empty());

        Answer answer = ask.answer("How is Alpha Steel?");

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).isNotEmpty();
    }

    @Test
    void risksShowTheReportsWordsAndTheAiSummaryWithTheirPage() {
        Answer answer = ask.answer("risks of Alpha Steel");

        assertThat(answer.lines()).extracting(Answer.Line::writtenBy)
                .containsExactly(Answer.WrittenBy.AI, Answer.WrittenBy.CODE);
        assertThat(answer.lines().get(1).text()).contains("A claim of made-up size is pending.");
        assertThat(answer.sources()).singleElement().satisfies(source -> {
            assertThat(source.kind()).isEqualTo(Answer.Kind.REPORT_QUOTE);
            assertThat(source.href()).endsWith("/pages/88/image");
        });
    }

    @Test
    void aCompanyWithNothingStoredSaysWhereToAddIt() {
        Answer answer = ask.answer("profit of Beta Power");

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).singleElement().satisfies(
                missing -> assertThat(missing.href()).isEqualTo("#/companies/" + MadeUpData.POWER));
    }

    @ParameterizedTest
    @ValueSource(strings = {"profit of Alpha", "How is Alpha?", "profit of Alpha Motors"})
    void aNameThatIsNotExactlyOneCompanyIsNotGuessed(String question) {
        Answer answer = ask.answer(question);

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.choices()).extracting(Answer.Choice::label)
                .containsExactlyInAnyOrder("Alpha Bank Limited", "Alpha Steel Limited");
        verifyNoInteractions(data.financials, data.scores);
    }

    @Test
    void aClickedCompanyChoiceAnswersTheSameQuestion() {
        Answer.Choice steel = ask.answer("profit of Alpha").choices().stream()
                .filter(choice -> choice.label().equals("Alpha Steel Limited")).findFirst().orElseThrow();

        assertThat(ask.answer(steel.question()).lines()).extracting(Answer.Line::value)
                .containsExactly("12340000000");
    }

    @Test
    void anUnfollowedCompanyIsNotAnsweredWithAnother() {
        Answer answer = ask.answer("profit of Zeta Motors");

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.missing()).singleElement()
                .satisfies(missing -> assertThat(missing.href()).isEqualTo("#/companies"));
    }

    @Test
    void twoKindsOfOneFundAreOfferedAndAClickAnswers() {
        Answer answer = ask.answer("nav of gamma flexi cap fund");

        assertThat(answer.lines()).isEmpty();
        assertThat(answer.choices()).extracting(Answer.Choice::label)
                .containsExactly("Gamma Flexi Cap Fund (Direct, Growth)", "Gamma Flexi Cap Fund (Regular, Growth)");
        assertThat(ask.answer(answer.choices().getFirst().question()).lines())
                .extracting(Answer.Line::value).contains("89.1234");
    }

    @Test
    void aFundShowsItsNavAndItsRankInItsType() {
        Answer answer = ask.answer("NAV of fund 100001");

        assertThat(answer.lines()).extracting(Answer.Line::value).containsExactly("89.1234", "3");
        assertThat(answer.lines().get(1).text()).contains("40", "Flexi Cap");
        assertThat(answer.sources()).extracting(Answer.Source::kind)
                .containsExactly(Answer.Kind.NAV, Answer.Kind.RANKING);
    }

    @Test
    void theLongestCategoryNameWins() {
        assertThat(ask.answer("top large and mid cap funds").missing()).singleElement()
                .satisfies(missing -> assertThat(missing.text()).contains("Large & Mid Cap"));
    }

    @Test
    void investmentsShowTheModulesFiguresAndCiteTheOwnersEntries() {
        Answer answer = ask.answer("my investments");

        assertThat(answer.lines()).extracting(Answer.Line::value)
                .contains("1000.00", "1100.00", "100.00", "9.50");
        assertThat(answer.sources()).extracting(Answer.Source::kind)
                .containsOnly(Answer.Kind.OWN_ENTRIES, Answer.Kind.NAV);
    }

    @Test
    void theDataQuestionShowsTheDateAndWhatWaits() {
        Answer answer = ask.answer("Is the data up to date?");

        assertThat(answer.lines()).extracting(Answer.Line::value).containsExactly("2026-06-29", "7");
        assertThat(answer.sources()).extracting(Answer.Source::href).contains("#/review");
        assertThat(answer.choices()).isEqualTo(List.of());
    }
}
