package com.financeengine.research.internal.explain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReplyCheckTest {

    private static final FactsText SENT = new FactsText("""
            Company: 3M Made Up
            Money is in crore rupees. Scores run from 0 to 100.
            Annual statement for the year ended 31 March 2026
            revenue: 1331.00 crore rupees
            profit after tax: -12.50 crore rupees
            basic earnings per share: 17.28 rupees
            return on equity: value 20.00 percent, score 75.00
            interest cover: value 4.50 times, score 50.00
            """, "3M Made Up", List.of(LocalDate.of(2026, 3, 31)));

    private static String check(String paragraph) {
        return ReplyCheck.text("{\"paragraphs\":[\"" + paragraph + "\"]}", SENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1,331 crore rupees.",
            "Revenue was 1331.00 crore and return on equity 20%, scoring 75 out of 100.",
            "There was a loss of 12.5 crore in the year ended 31 March 2026.",
            "Profit after tax was -12.50 crore in March 2026.",
            "In 2026 the score was 75.",
            "3M Made Up had revenue of ₹1,331 crore.",
            "One of the scores is 75."})
    void numbersThatWereSentAreAccepted(String paragraph) {
        assertThat(check(paragraph)).isEqualTo(paragraph);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1332 crore.",
            "Return on equity was about 21 percent.",
            "Revenue was -1331 crore.",
            "Revenue grew 31%.",
            "Revenue was 2026 crore.",
            "The margin was 2026%.",
            "Revenue was 1331 lakh.",
            "Revenue was 1.331 thousand crore.",
            "Revenue doubled.",
            "Profit fell by half.",
            "Return was twenty percent.",
            "Return was ２０ percent.",
            "Return was ½.",
            "Revenue was 1331m.",
            "Revenue was .5 crore.",
            "In FY26 revenue was 1331 crore."})
    void aNumberThatWasNotSentRejectsTheReply(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Earnings per share were 17.28 rupees, or ₹17.28.",
            "Interest cover was 4.50 times, or 4.50x.",
            "Revenue was Rs. 1,331 crore, a debt-to-equity remark aside.",
            "Revenue was 1,331 crores of rupees.",
            "Return on equity was 20.00 per cent.",
            "For 2026, one of the scores is 75.",
            "The loss of ₹12.50 crore is a company's own figure."})
    void aNumberKeepingItsUnitIsAccepted(String paragraph) {
        assertThat(check(paragraph)).isEqualTo(paragraph);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue rose fivefold.", "Revenue rose tenfold.", "Revenue rose hundredfold.",
            "Revenue is doubling.", "Profit is halving.", "Revenue is tripling.",
            "Revenue quadrupled.", "It was one percent.", "It was one crore.",
            "It was a third.", "It was one-fifth.", "No one crore here.", "Debt was nil.",
            "It was twentyfive."})
    void numbersInWordsAreRejected(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    // zero is a sent number, so a loose "000" would pass as it
    @ParameterizedTest
    @ValueSource(strings = {
            "The score was 75 000.", "The score was 75\u00a0000.", "The score was 75\u202f000.",
            "The score was 75\u2009000.", "The score was 75'000.", "The score was 75\u2019000.",
            "The score was 75\u200b000.", "The score was 75\u2060000.", "The score was 7\u00ad5.",
            "The score was 75, 000.", "The score was 75. 000.", "The score was 75,000.",
            "The score was 75 100."})
    void splitDigitGroupsAndInvisibleCharactersAreRejected(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1331 bn.", "Revenue was 1331 mn.", "Revenue was 1331 k.",
            "Revenue was 1331 lac.", "Revenue was 1331 lacs.", "The score was 75 bn.",
            "The score was 75 mn.", "The score was 75 k.", "The score was 75 lac.",
            "The score was 75 lacs.", "The score was 75 cr.", "The score was 75 basis points."})
    void otherScalesAreRejected(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1331 rupees.", "Revenue was ₹1331.", "Revenue was 1331%.",
            "Revenue was 1,331.", "Revenue was 1331 times.", "Return on equity was 20 crore.",
            "Return on equity was 20.", "The score was 75%.", "The score was 75 crore.",
            "The score was ₹75.", "The score was INR 75.", "The score was rupees 75.",
            "Earnings per share were 17.28 crore.", "Interest cover was 4.50 percent.",
            "Revenue was 2026 rupees.", "Revenue was ₹2026.", "Revenue was INR 2026.",
            "Revenue of 2026 was seen.", "The score was 2026.",
            "Return was several percent.", "Revenue rose many times."})
    void aNumberGivenAnotherUnitIsRejected(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Profit after tax was - 12.5 crore.", "Revenue was (1331) crore.",
            "Revenue was (1,331 crore).", "Revenue was - 1331 crore.",
            "Revenue was \u2013 1331 crore.", "Revenue was minus 1331 crore.",
            "Revenue was negative 1331 crore.", "There was a loss of 1331 crore.",
            "Profit after tax was 12.50 crore.", "Scores ran 75-100."})
    void aFlippedSignIsRejected(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The score was 75 pct.", "The score was 75 percentage.", "The score was 75 per-cent.",
            "The score was 75 per  cent.", "The score was 75 INR.", "The score was 75 Rs.",
            "The score was 75 L.", "The score was 75 crs.", "The score was 75 mln.",
            "The score was 75 bln.", "The score was 75 mil.", "The score was 75 trn.",
            "The score was 75 L, and more.", "The score was 75.L now.",
            "Return on equity was 20 pct.", "Return on equity was 20.00 per  cent.",
            "Revenue was 1,331 crore dollars.", "Revenue was USD 1,331 crore.",
            "Revenue was US$ 1,331 crore.", "Revenue was INR 1,331 crore.",
            "Revenue was 1,331 crore USD.", "Revenue was ₹1,331 crore dollars.",
            "Revenue was 1,331 crore L.", "Earnings were 17.28 rupees dollars.",
            "Revenue was USD: 1,331 crore.", "The score was over 75.", "The score was 75"})
    void onlyTheAllowedMayStandAroundANumber(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The score was 75\",\"000.", "The score was 75\",\"L.",
            "Revenue was 1,331\",\"lakh.", "Return was 20 per\",\"cent.",
            "Revenue was USD\",\"1,331 crore.", "The score was 75\\n000.",
            "Return was 20 per\\ncent."})
    void aNumberCannotBeSplitFromWhatChangesIt(String inside) {
        assertThatThrownBy(() -> check(inside)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1,331 crore and the score was 75 out of 100.",
            "Return on equity was 20.00 percent, which scored 75.",
            "Interest cover was 4.50 times, while the score was 50.00.",
            "Return on equity is 20% with a score of 75.",
            "Profit after tax was -12.50 crore, but revenue was 1,331 crore.",
            "Revenue was ₹1,331 crore for the year ended 31 March 2026.",
            "In the year ended March 2026, revenue was Rs 1,331 crore.",
            "Earnings per share were 17.28 rupees. Interest cover was 4.50 times.",
            "Scores run from 0 to 100. The score for return on equity is 75.00."})
    void ordinarySentencesAreAccepted(String paragraph) {
        assertThat(check(paragraph)).isEqualTo(paragraph);
    }

    @Test
    void lossesOfSayTheSignAsLossOfDoes() {
        assertThat(check("It had losses of 12.5 crore.")).isNotEmpty();
        assertThatThrownBy(() -> check("It had losses of 1,331 crore."))
                .isInstanceOf(ReplyRejectedException.class);
    }

    @Test
    void theCompanyNameIsSetAsideOnlyAsAWholeWord() {
        FactsText sent = new FactsText("score 75\n", "Ten", List.of());

        assertThat(ReplyCheck.text("{\"paragraphs\":[\"Ten scored 75.\"]}", sent))
                .isEqualTo("Ten scored 75.");
        assertThatThrownBy(() -> ReplyCheck.text("{\"paragraphs\":[\"It rose Tenfold.\"]}", sent))
                .isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "See http://example.test now.", "See www.example.test now.", "A [link](x) here.",
            "A <b>bold</b> word.", "**Strong** revenue."})
    void linksAndMarkupRejectTheReply(String paragraph) {
        assertThatThrownBy(() -> check(paragraph)).isInstanceOf(ReplyRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Revenue was 1331 crore.", "```json\n{\"paragraphs\":[\"a\"]}\n```", "{}", "[]",
            "{\"paragraphs\":[]}", "{\"paragraphs\":[\" \"]}", "{\"paragraphs\":[5]}",
            "{\"paragraphs\":\"a\"}", "{\"paragraphs\":[\"a\"],\"advice\":\"buy\"}",
            "{\"paragraphs\":[\"a\"]} more",
            "{\"paragraphs\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]}"})
    void aReplyOfAnyOtherShapeIsRejected(String reply) {
        assertThatThrownBy(() -> ReplyCheck.text(reply, SENT))
                .isInstanceOf(ReplyRejectedException.class);
    }

    @Test
    void paragraphsAreKeptApartAndAnOverlongReplyIsRejected() {
        assertThat(ReplyCheck.text("{\"paragraphs\":[\"A.\",\"B.\"]}", SENT))
                .isEqualTo("A.\n\nB.");
        assertThatThrownBy(() -> check("a".repeat(4001)))
                .isInstanceOf(ReplyRejectedException.class);
    }

    @Test
    void theReasonNeverRepeatsTheReply() {
        assertThatThrownBy(() -> check("Secretword 999"))
                .hasMessageNotContaining("Secretword").hasMessageNotContaining("999");
    }
}
