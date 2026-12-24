package com.financeengine.filings.internal.notes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class NoteCheckTest {

    private static final Map<Integer, String> PAGES = Map.of(
            4, "Claims of ₹ 123 crore are\nnot acknowledged as debt.\nThe margin fell 2.5% in 2025.\n"
                    + "The result was a change of (45) crore. Demand may double.",
            7, "Raw material prices remain volatile.");

    private static String note(String topic, String quote, Object page, String summary) {
        return JsonMapper.shared().writeValueAsString(
                Map.of("topic", topic, "quote", quote, "page", page, "summary", summary));
    }

    private static String reply(String... notes) {
        return "{\"notes\":[" + String.join(",", notes) + "]}";
    }

    private static List<NoteCheck.Checked> check(String reply) {
        return NoteCheck.notes(reply, pages(PAGES)).notes();
    }

    private static Map<Integer, NoteCheck.Page> pages(Map<Integer, String> texts) {
        return texts.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, page -> NoteCheck.Page.of(page.getValue())));
    }

    @Test
    void keepsANoteWhoseQuoteIsOnItsPageWhateverTheLineBreaks() {
        String reply = reply(note("Disputed claims", "Claims of ₹ 123 crore are not acknowledged as debt.", 4,
                "The company disputes claims of ₹123 crores. It has not booked them."));

        assertThat(check(reply)).containsExactly(new NoteCheck.Checked("Disputed claims",
                "Claims of ₹ 123 crore are not acknowledged as debt.", 4,
                "The company disputes claims of ₹123 crores. It has not booked them."));
    }

    @Test
    void anEmptyListIsAReply() {
        assertThat(check("{\"notes\":[]}")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // not on the page, or on another one
            "Claims of ₹ 999 crore are not acknowledged | 4",
            "Raw material prices remain volatile. | 4",
            // not a page that was sent
            "Raw material prices remain volatile. | 9",
            // cut out of a longer number or word, or away from its sign
            "23 crore are not acknowledged | 4",
            "5% in 2025. | 4",
            "The margin fell 2 | 4",
            "45) crore | 4",
            "aterial prices remain | 7",
            "Raw material prices remain volat | 7"})
    void rejectsAQuoteThatIsNotOnThePage(String quote, int page) {
        assertThatThrownBy(() -> check(reply(note("Claims", quote, page, "A risk."))))
                .isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Claims of ₹124 crore are disputed.",
            "Claims of ₹123 lakh are disputed.",
            "Claims of $123 crore are disputed.",
            "Claims of ₹-123 crore are disputed.",
            "Claims of 123 are disputed.",
            "Claims of ₹123 crore are twice the profit.",
            "Claims of ₹123 crore are about half.",
            "Claims run into millions.",
            "Claims of ½ are disputed.",
            "Claims of ₹1\u200b23 crore are disputed.",
            "See www.example.com for claims.",
            "See [the note](x).",
            "One. Two. Three.",
            ""})
    void rejectsASummaryThatAddsSomethingToTheQuote(String summary) {
        String reply = reply(note("Claims", "Claims of ₹ 123 crore are not acknowledged as debt.", 4, summary));

        assertThatThrownBy(() -> check(reply)).isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void readsTheSignOfAFigureInBrackets() {
        String quote = "The result was a change of (45) crore.";

        assertThat(check(reply(note("Change", quote, 4, "A change of (45) crore.")))).hasSize(1);
        assertThatThrownBy(() -> check(reply(note("Change", quote, 4, "A change of 45 crore."))))
                .isInstanceOf(NoteRejectedException.class);
    }

    private static List<NoteCheck.Checked> quoting(String page, String quote, String summary) {
        return NoteCheck.notes(reply(note("Claims", quote, 1, summary)), pages(Map.of(1, page))).notes();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            // the tail of a sentence, which drops its "not"
            "Claims of one party are not acknowledged as debt. | acknowledged as debt.",
            "The claims against us are not acknowledged as a debt. | acknowledged as a debt.",
            // the head of one
            "The company is liable for these claims only if it loses. | The company is liable for these claims",
            // too few words
            "Demand fell. Volatile. | Volatile.",
            "It is so. The risk is high. | The risk is high.",
            // an abbreviation does not end a sentence or clause
            "We owe Rs. 123 crore to the lenders. | 123 crore to the lenders.",
            "Dues of M/s. Made Up and Co. are still not paid. | are still not paid."})
    void rejectsAQuoteCutInsideASentence(String page, String quote) {
        assertThatThrownBy(() -> quoting(page, quote, "A risk.")).isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "Heading. The claims are not yet paid. More follows. | The claims are not yet paid.",
            "In our view, the claims are not yet paid; we disagree. | the claims are not yet paid",
            "Note: the claims are not yet paid, they say. | the claims are not yet paid,",
            "He wrote \"all is well.\" The claims are not yet paid | The claims are not yet paid"})
    void keepsAWholeSentenceOrClause(String page, String quote) {
        assertThat(quoting(page, quote, "A risk.")).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "Amount in ₹: 123 was booked as a loss. | 123 was booked as a loss.",
            "Amount (₹): 123 was booked as a loss. | 123 was booked as a loss.",
            "Change – : 45 was booked as a loss. | 45 was booked as a loss.",
            "The loss booked in the year was 45, crore. | The loss booked in the year was 45,",
            "The loss booked in the year was 5 lakh, crore. | The loss booked in the year was 5 lakh,",
            "The margin of the year was 45: %. | The margin of the year was 45:"})
    void rejectsAQuoteThatCutsANumberFromItsUnitMoneyMarkOrSign(String page, String quote) {
        assertThatThrownBy(() -> quoting(page, quote, "A risk.")).isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Exposure is 5 lakh.", "Exposure is 5 crore.", "Exposure is a crore.",
            "Exposure is a lakh."})
    void lakhCroreIsOneUnit(String summary) {
        String page = "The exposure of the group is 5 lakh crore, or about a lakh crore more.";

        assertThatThrownBy(() -> quoting(page, page, summary)).isInstanceOf(NoteRejectedException.class);
        assertThat(quoting(page, page, "Exposure is 5 lakh crores, a lakh crore more.")).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "The exposure of the group is 5 trillion in all. | Exposure is 5.",
            "The exposure of the group is 5 tn in all. | Exposure is 5.",
            "The exposure of the group is 5 in all. | Exposure is 5 tn.",
            "The exposure of the group is 5 lakh-crore in all. | Exposure is 5 lakh.",
            "The exposure of the group is 5 lakh-crore in all. | Exposure is 5 crore.",
            "The exposure is about a lakh-crore in all. | Exposure is a crore.",
            "The change in the cash flow was - 45 crore. | A change of 45 crore.",
            "The change in the cash flow was \u2013 45 crore. | A change of 45 crore.",
            "The change in the cash flow was ( 45 ) crore. | A change of 45 crore."})
    void rejectsASummaryThatDropsAScaleOrASpacedSign(String page, String summary) {
        assertThatThrownBy(() -> quoting(page, page, summary)).isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "The exposure of the group is 5 trillion in all. | Exposure is 5 trillion.",
            "The exposure of the group is 5 tn in all. | Exposure is 5 tn.",
            "The exposure of the group is 5 lakh-crore in all. | Exposure is 5 lakh crore.",
            "The exposure is about a lakh-crore in all. | Exposure is a lakh crore.",
            "The change in the cash flow was - 45 crore. | A change of -45 crore."})
    void keepsASummaryThatWritesThemAnotherWay(String page, String summary) {
        assertThat(quoting(page, page, summary)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "The loss booked in the year was 45, trillion. | The loss booked in the year was 45,",
            "The loss booked in the year was 45, tn. | The loss booked in the year was 45,",
            "Change in the year, - 45 was booked as a loss. | 45 was booked as a loss."})
    void rejectsAQuoteThatCutsOffThoseToo(String page, String quote) {
        assertThatThrownBy(() -> quoting(page, quote, "A risk.")).isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void anEnDashIsAMinus() {
        String page = "The change in the cash flow was \u201345 crore.";

        assertThat(quoting(page, page, "A change of -45 crore.")).hasSize(1);
        assertThat(quoting(page, page, "A change of \u201345 crore.")).hasSize(1);
        assertThatThrownBy(() -> quoting(page, page, "A change of 45 crore."))
                .isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u00a0", "\u00a0\u00a0\u00a0", "\u202f"})
    void aTextOfOnlyNonBreakingSpacesIsRejected(String blank) {
        String quote = "Raw material prices remain volatile.";

        assertThatThrownBy(() -> check(reply(note("Prices", blank, 7, "Prices move."))))
                .isInstanceOf(NoteRejectedException.class);
        assertThatThrownBy(() -> check(reply(note(blank, quote, 7, "Prices move."))))
                .isInstanceOf(NoteRejectedException.class);
        assertThatThrownBy(() -> check(reply(note("Prices", quote, 7, blank))))
                .isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Prices halved.", "Prices rose tenfold.", "Prices quadrupled.", "Prices tripled.",
            "Prices are doubling.", "A couple of prices moved."})
    void rejectsAMultipleInWordsThatTheQuoteDoesNotHave(String summary) {
        assertThatThrownBy(() -> check(reply(note("Prices", "Raw material prices remain volatile.", 7, summary))))
                .isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void aTopicHasNoNumberOfItsOwn() {
        assertThatThrownBy(() -> check(reply(note("Top 3 risks", "Raw material prices remain volatile.", 7,
                "Prices move.")))).isInstanceOf(NoteRejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not json",
            "[]",
            "{}",
            "{\"notes\":{}}",
            "{\"notes\":[],\"advice\":\"sell\"}",
            "{\"notes\":[1]}",
            "{\"notes\":[{\"topic\":\"a\",\"quote\":\"Raw material prices\",\"page\":7}]}",
            "{\"notes\":[{\"topic\":\"a\",\"quote\":\"Raw material prices\",\"page\":\"7\",\"summary\":\"b\"}]}",
            "{\"notes\":[{\"topic\":\"a\",\"quote\":\"Raw material prices\",\"page\":7,\"summary\":\"b\",\"rank\":1}]}"})
    void rejectsAnotherShape(String reply) {
        assertThatThrownBy(() -> check(reply)).isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void keepsTheNotesThatPassAndCountsTheRest() {
        String good = note("Prices", "Raw material prices remain volatile.", 7, "Prices move.");
        String absent = note("Debt", "The debt of the company may rise.", 7, "Debt rises.");
        String added = note("Prices", "Raw material prices remain volatile.", 7, "Prices rose 9%.");

        NoteCheck.Result result = NoteCheck.notes(reply(absent, good, added, "1"), pages(PAGES));

        assertThat(result.notes()).extracting(NoteCheck.Checked::topic).containsExactly("Prices");
        assertThat(result.dropped()).isEqualTo(3);
    }

    @Test
    void rejectsAReplyInWhichEveryNoteFails() {
        String absent = note("Debt", "The debt of the company may rise.", 7, "Debt rises.");

        assertThatThrownBy(() -> check(reply(absent, absent))).isInstanceOf(NoteRejectedException.class)
                .hasMessageContaining("whole sentence");
    }

    @Test
    void aHeadingEndIsAPlaceToStartAndNeverToEnd() {
        String text = "It is so. Disputed Claims The company does not accept them. More";
        Map<Integer, NoteCheck.Page> page =
                Map.of(1, new NoteCheck.Page(text, Set.of("It is so. Disputed Claims".length()), null));
        String start = note("Claims", "The company does not accept them.", 1, "A claim.");
        String end = note("Claims", "It is so. Disputed Claims", 1, "A claim.");

        assertThat(NoteCheck.notes(reply(start), page).notes()).hasSize(1);
        assertThatThrownBy(() -> NoteCheck.notes(reply(end), page)).isInstanceOf(NoteRejectedException.class);
        assertThatThrownBy(() -> quoting(text, "The company does not accept them.", "A claim."))
                .isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void aQuoteThatThePageDoesNotShowSoIsRejected() {
        Map<Integer, NoteCheck.Page> page = Map.of(1, new NoteCheck.Page(
                "The company is liable for it. It is not so.", Set.of(), "It is not so. The company is liable for it."));
        String across = note("Claims", "The company is liable for it. It is not so.", 1, "A claim.");

        assertThatThrownBy(() -> NoteCheck.notes(reply(across), page)).isInstanceOf(NoteRejectedException.class);
    }

    @Test
    void rejectsMoreThanTenNotes() {
        String one = note("Prices", "Raw material prices remain volatile.", 7, "Prices move.");

        assertThat(check(reply(Collections.nCopies(10, one).toArray(String[]::new)))).hasSize(10);
        assertThatThrownBy(() -> check(reply(Collections.nCopies(11, one).toArray(String[]::new))))
                .isInstanceOf(NoteRejectedException.class);
    }
}
