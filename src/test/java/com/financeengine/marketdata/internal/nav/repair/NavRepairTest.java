package com.financeengine.marketdata.internal.nav.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelState;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.profile.NavDateFormat;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.profile.Separator;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class NavRepairTest {

    private static final int FUNDS = 200;
    private static final LocalDate STORED_DATE = LocalDate.of(2026, 3, 9);
    private static final LocalDate FILE_DATE = LocalDate.of(2026, 3, 10);
    private static final String LATEST_HEADER = BuiltInHeaders.LATEST;
    // Names the rules know, in another order.
    private static final String REORDERED = "Date;Net Asset Value;Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option";
    // Names only the model can place.
    private static final String RENAMED = "Code,Growth ISIN,Reinvest ISIN,Fund,Plan Type,Choice,Value,As On";
    private static final String GOOD_REPLY = """
            Here is the answer:
            ```
            scheme_code=1
            isin_growth=2
            isin_reinvestment=3
            name=4
            plan=5
            option=6
            nav=7
            date=8
            ```
            """;

    private final Map<String, String> files = new HashMap<>();
    private final FakeModel model = new FakeModel();
    private final FakeStored stored = new FakeStored();
    private final FakeProfiles profiles = new FakeProfiles();
    private final List<Repair> repairs = new ArrayList<>();
    private final FakeMemory memory = new FakeMemory();
    private final NavRepair repair = new NavRepair(source(), profiles, stored, memory, model, this::repairs,
            Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC,
            new NavChecks(100, new BigDecimal("5")));

    @Test
    void retriesADownloadFailureInAnHour() {
        for (String step : List.of("fetch-latest", "fetch-history")) {
            RepairOutcome outcome = repair.examine(failed(step, "{}", IOException.class));

            assertThat(outcome).isEqualTo(new RepairOutcome.RetryLater(Duration.ofHours(1)));
        }
        assertThat(model.asked).isEmpty();
    }

    @Test
    void doesNotRepairAFetchThatFailedForGood() {
        assertNotRepairable(repair.examine(failed("fetch-latest", "{}", PermanentStepException.class)));
    }

    @Test
    void proposesAProfileFromTheRulesAlone() {
        String file = latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"));

        RepairOutcome.Proposed proposed = proposed(examineLatest(file));

        assertThat(proposed.proposedBy()).isEqualTo(ProposedBy.RULES);
        assertThat(profileOf(proposed)).isEqualTo(new ReadingProfile(NavLayout.LATEST, REORDERED,
                Separator.SEMICOLON, NavDateFormat.DD_MMM_YYYY,
                new ReadingProfile.Columns(3, 4, 5, 6, 7, 8, 2, 1)));
        assertThat(model.asked).isEmpty();
        assertThat(profiles.added).as("examine writes nothing").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {",", "|", "\t"})
    void findsTheSeparatorItself(String separator) {
        String header = LATEST_HEADER.replace(";", separator);

        RepairOutcome.Proposed proposed = proposed(examineLatest(
                latest(header, separator, i -> row(separator, i, "10-Mar-2026"))));

        assertThat(profileOf(proposed).separator().mark()).isEqualTo(separator.charAt(0));
    }

    @Test
    void findsANewDateFormatUnderTheBuiltInHeader() {
        String file = latest(LATEST_HEADER, ";", i -> row(";", i, "2026-03-10"));

        RepairOutcome.Proposed proposed = proposed(examineLatest(file));

        assertThat(profileOf(proposed).dateFormat()).isEqualTo(NavDateFormat.ISO);
        assertThat(proposed.proposedBy()).isEqualTo(ProposedBy.RULES);
    }

    @Test
    void doesNotRepairAFileWhoseLayoutHasNotChanged() {
        assertNotRepairable(examineLatest(latest(LATEST_HEADER, ";", i -> row(";", i, "10-Mar-2026"))));
        assertThat(model.asked).isEmpty();
    }

    @Test
    void doesNotRepairAHeaderThatAlreadyHasAProfile() {
        profiles.existing = true;

        assertNotRepairable(examineLatest(latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"))));
    }

    @Test
    void showsTheOwnerWhatWasReadAndHowItCompares() {
        String file = latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"));

        JsonNode evidence = JsonMapper.shared().readTree(proposed(examineLatest(file)).evidenceJson());

        assertThat(evidence.get("oldHeader").asString()).isEqualTo(LATEST_HEADER);
        assertThat(evidence.get("newHeader").asString()).isEqualTo(REORDERED);
        assertThat(evidence.get("columns")).hasSize(8);
        assertThat(evidence.get("columns").get(0).get("field").asString()).isEqualTo("scheme_code");
        assertThat(evidence.get("columns").get(0).get("column").asInt()).isEqualTo(3);
        assertThat(evidence.get("columns").get(0).get("heading").asString()).isEqualTo("Scheme Code");
        assertThat(evidence.get("checks")).hasSize(9);
        assertThat(evidence.get("samples")).hasSize(5);
        JsonNode sample = evidence.get("samples").get(0);
        assertThat(sample.get("storedNav").asString()).isEqualTo("11");
        assertThat(sample.get("newNav").asString()).isEqualTo("11.01");
        assertThat(sample.get("storedDate").asString()).isEqualTo("2026-03-09");
        assertThat(sample.get("newDate").asString()).isEqualTo("2026-03-10");
    }

    @Test
    void storesTheApprovedProfileOnlyWhenTheWritingIsRun() {
        RepairOutcome.Proposed proposed =
                proposed(examineLatest(latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"))));
        UUID id = UUID.randomUUID();

        Runnable writing = repair.apply(id, proposed.patchJson());
        assertThat(profiles.added).isEmpty();
        writing.run();

        assertThat(profiles.added).containsExactly(Map.entry(id, profileOf(proposed)));
    }

    @Test
    void sendsOnlyTheHeaderThreeRowsAndTheFixedDescription() {
        String longName = "N".repeat(600);
        model.replies.add(GOOD_REPLY);
        StringBuilder file = new StringBuilder(RENAMED).append("\n\n")
                .append("Open Ended Schemes(Equity Scheme - Large Cap Fund)\n\nSome Mutual Fund\n\n")
                .append(row(",", 1, "10-Mar-2026").replace("Fund 1", longName)).append('\n');
        for (int i = 2; i <= FUNDS; i++) {
            file.append(row(",", i, "10-Mar-2026")).append('\n');
            stored.add(i, STORED_DATE);
        }
        stored.add(1, STORED_DATE);

        proposed(examineLatest(file.toString()));

        assertThat(model.asked).hasSize(1);
        ModelRequest request = model.asked.getFirst();
        assertThat(request.purpose()).isEqualTo("nav-repair");
        assertThat(request.instructions()).isEqualTo(ModelColumns.INSTRUCTIONS);
        assertThat(request.untrustedText()).isEqualTo(String.join("\n", RENAMED,
                row(",", 1, "10-Mar-2026").replace("Fund 1", longName).substring(0, 500),
                row(",", 2, "10-Mar-2026"), row(",", 3, "10-Mar-2026")));
        // Nothing stored: not a stored name or price of a fund.
        assertThat(request.instructions() + request.untrustedText()).doesNotContain("FUND ", "DIRECT", "GROWTH");
    }

    // marketdata also keeps which funds the owner follows.
    @Test
    void neverReadsWhichFundsAreFollowed() throws IOException {
        Path sources = Path.of("src/main/java/com/financeengine/marketdata/internal/nav/repair");

        try (Stream<Path> paths = Files.list(sources)) {
            for (Path path : paths.toList()) {
                assertThat(Files.readString(path).toLowerCase(Locale.ROOT)).as(path.toString())
                        .doesNotContain("followed_", "followedschemes", "navloader", "navtables", "portfolio");
            }
        }
    }

    @Test
    void takesTheColumnsFromTheModel() {
        model.replies.add(GOOD_REPLY);

        RepairOutcome.Proposed proposed = proposed(examineLatest(renamed()));

        assertThat(proposed.proposedBy()).isEqualTo(ProposedBy.MODEL);
        assertThat(profileOf(proposed).columns()).isEqualTo(new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8));
        assertThat(model.discarded).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "I cannot tell.",
        "scheme_code=1\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7",
        "scheme_code=1\nscheme_code=1\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7\ndate=8",
        "scheme_code=1\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7\ndate=9",
        "scheme_code=0\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7\ndate=8",
        "scheme_code=1\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7\ndate=7",
        "scheme_code=1\nisin_growth=2\nisin_reinvestment=3\nname=4\nplan=5\noption=6\nnav=7 or 8\ndate=8",
    })
    void discardsAReplyItCannotUseAndAsksOnceMore(String reply) {
        model.replies.add(reply);
        model.replies.add(reply);

        assertNotRepairable(examineLatest(renamed()));

        assertThat(model.asked).hasSize(2);
        assertThat(model.discarded).isEqualTo(model.asked);
        assertNotRepairable(examineLatest(renamed()));
        assertThat(model.asked).as("never more than two calls for a header").hasSize(2);
        ModelRequest second = model.asked.get(1);
        assertThat(second.untrustedText()).isEqualTo(model.asked.getFirst().untrustedText());
        assertThat(second.instructions()).startsWith(ModelColumns.INSTRUCTIONS)
                .contains("could not be used").doesNotContain("I cannot tell", "7 or 8");
    }

    @Test
    void usesTheSecondReply() {
        model.replies.add("no idea");
        model.replies.add(GOOD_REPLY);

        assertThat(proposed(examineLatest(renamed())).proposedBy()).isEqualTo(ProposedBy.MODEL);
        assertThat(model.discarded).containsExactly(model.asked.getFirst());
    }

    @Test
    void asksNothingWhileAProposalForTheHeaderIsOpen() {
        model.replies.add(GOOD_REPLY);
        String file = renamed();
        RepairOutcome.Proposed first = proposed(examineLatest(file));
        repairs.add(new Repair(UUID.randomUUID(), UUID.randomUUID(), "marketdata.nav-collection", "load-latest",
                RepairStatus.PROPOSED, ProposedBy.MODEL, null, first.evidenceJson(), Instant.EPOCH, null));

        assertNotRepairable(examineLatest(file));

        assertThat(model.asked).hasSize(1);
    }

    @Test
    void usesAnEarlierReplyAgainWithoutAsking() {
        model.replies.add(GOOD_REPLY);
        String file = renamed();
        stored.funds.clear();
        stored.prices.clear();
        assertNotRepairable(examineLatest(file));
        stored.addAll(FUNDS);

        assertThat(proposed(examineLatest(file)).proposedBy()).isEqualTo(ProposedBy.MODEL);
        assertThat(model.asked).hasSize(1);
    }

    @Test
    void countsFailedCallsButNotOnesHeldBack() {
        String file = renamed();
        model.failure = new ModelUnavailableException("limit", Duration.ofMinutes(7));
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> examineLatest(file)).isInstanceOf(StepDeferredException.class);
        }
        model.failure = new ModelUnavailableException("down", Duration.ZERO);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> examineLatest(file)).isInstanceOf(ModelUnavailableException.class);
        }

        assertNotRepairable(examineLatest(file));
        assertThat(model.attempts).isEqualTo(5);
    }

    @Test
    void asksOnceForARefusedRequest() {
        String file = renamed();
        model.failure = new ModelRejectedException("too long");

        assertNotRepairable(examineLatest(file));
        assertNotRepairable(examineLatest(file));

        assertThat(model.attempts).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void proposesNothingAgainForAHeaderTheOwnerTurnedDown(boolean byModel) {
        model.replies.add(GOOD_REPLY);
        String file = byModel ? renamed() : latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"));
        RepairOutcome.Proposed first = proposed(examineLatest(file));
        repairs.add(new Repair(UUID.randomUUID(), UUID.randomUUID(), "marketdata.nav-collection", "load-latest",
                RepairStatus.REJECTED, first.proposedBy(), null, first.evidenceJson(), Instant.EPOCH,
                Instant.EPOCH));

        assertNotRepairable(examineLatest(file));
        // Remembered even when the repair is no longer among the recent ones.
        repairs.clear();
        assertNotRepairable(examineLatest(file));

        assertThat(model.asked).hasSize(byModel ? 1 : 0);
    }

    @Test
    void refusesALatestFileDatedBeforeTheStoredPrices() {
        String file = latest(REORDERED, ";", i -> reordered(i, i <= 3 ? "08-Mar-2026" : "10-Mar-2026"));

        assertFails("new dates", examineLatest(file));
    }

    @Test
    void allowsAVeryFewOlderDates() {
        String file = latest(REORDERED, ";", i -> reordered(i, i <= 2 ? "08-Mar-2026" : "10-Mar-2026"));

        proposed(examineLatest(file));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-", "/", "."})
    void refusesADayFirstReadingOfDatesWrittenMonthFirst(String mark) {
        String file = latest(REORDERED, ";", i -> reordered(i,
                String.join(mark, i == FUNDS ? List.of("03", "25", "2026") : List.of("10", "03", "2026"))));

        assertNotRepairable(examineLatest(file));
    }

    @Test
    void refusesTwoColumnsThatCouldBeThePrice() {
        String file = latest(REORDERED + ";Repurchase Price", ";",
                i -> reordered(i, "10-Mar-2026") + ";" + share(i, "0.99"));

        assertFails("price column", examineLatest(file));
    }

    @Test
    void refusesTwoPossiblePriceColumnsNamedByTheModel() {
        model.replies.add(GOOD_REPLY);
        String file = latest(RENAMED + ",Other", ",", i -> row(",", i, "10-Mar-2026") + "," + share(i, "1.01"));

        assertFails("price column", examineLatest(file));
    }

    @Test
    void allowsAnotherNumberColumnThatCannotBeThePrice() {
        String file = latest(REORDERED + ";Units", ";",
                i -> reordered(i, "10-Mar-2026") + ";" + share(i, "1000"));

        proposed(examineLatest(file));
    }

    @Test
    void tellsColumnsApartByThePriceOfTheSameDate() {
        String file = latest(REORDERED + ";Repurchase Price", ";",
                i -> reordered(i, "09-Mar-2026") + ";" + share(i, "0.99"));
        stored.sameAsFile(0);

        proposed(examineLatest(file));
    }

    @Test
    void sendsNothingThatDoesNotLookLikeATable() {
        for (String file : List.of("", "<!DOCTYPE html>\n<html>\n<p>Error, try, again, a, b, c, d, e</p>\n",
                RENAMED + "\n", RENAMED + "\n" + row(",", 1, "10-Mar-2026") + "\n",
                "Code,Fund,Value,As On,a,b,c\n1,x,2,3,4,5,6\n1,x,2,3,4,5,6\n1,x,2,3,4,5,6\n")) {
            assertNotRepairable(examineLatest(file));
        }
        assertThat(model.asked).isEmpty();
    }

    @Test
    void reportsAModelThatIsOffAndStillRunsTheRules() {
        model.failure = new ModelNotConfiguredException("off");
        assertNotRepairable(examineLatest(renamed()));
        assertThat(examineLatest(latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026"))))
                .isInstanceOf(RepairOutcome.Proposed.class);
    }

    @Test
    void reportsARejectedRequest() {
        model.failure = new ModelRejectedException("too long");

        assertNotRepairable(examineLatest(renamed()));
    }

    @Test
    void waitsForALimitAndFailsOnAFailedCall() {
        String file = renamed();
        model.failure = new ModelUnavailableException("limit", Duration.ofMinutes(7));
        assertThatThrownBy(() -> examineLatest(file)).isInstanceOfSatisfying(StepDeferredException.class,
                e -> assertThat(e.delay()).isEqualTo(Duration.ofMinutes(7)));

        model.failure = new ModelUnavailableException("down", Duration.ZERO);
        assertThatThrownBy(() -> examineLatest(file)).isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void refusesAFileWithTooFewRows() {
        stored.addAll(99);

        assertFails("size", examineLatest(file(REORDERED, ";", 99, i -> reordered(i, "10-Mar-2026"))));
    }

    @Test
    void refusesAFileWithTooManyHeldRows() {
        String file = latest(REORDERED, ";", i -> i <= 11 ? reordered(i, "10-Mar-2026").replace(";INF", ";x;INF")
                : reordered(i, "10-Mar-2026"));

        assertFails("held rows", examineLatest(file));
    }

    @Test
    void refusesOtherFundsIsins() {
        String file = latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026")
                .replace(isin("G", i), isin("G", i <= 3 ? i + 1 : i)));

        assertFails("identity", examineLatest(file));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "name=4\nplan=6\noption=5",
        "name=5\nplan=4\noption=6",
        "name=6\nplan=5\noption=4",
    })
    void refusesSwappedNameColumns(String columns) {
        model.replies.add(GOOD_REPLY.replace("name=4\nplan=5\noption=6", columns));

        assertFails("names", examineLatest(renamed()));
    }

    @Test
    void allowsAFewRenamedFunds() {
        String file = latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026")
                .replace(";Fund " + i + ";", i <= 10 ? ";Renamed " + i + ";" : ";  fund   " + i + ";"));

        proposed(examineLatest(file));
    }

    @Test
    void refusesMoreRenamedFunds() {
        String file = latest(REORDERED, ";", i -> reordered(i, "10-Mar-2026")
                .replace(";Fund " + i + ";", i <= 11 ? ";Renamed " + i + ";" : ";Fund " + i + ";"));

        assertFails("names", examineLatest(file));
    }

    @Test
    void refusesPricesThatDifferOnTheSameDate() {
        String file = latest(REORDERED, ";", i -> reordered(i, "09-Mar-2026"));
        // All but three equal the stored price; three are within the held limit.
        stored.sameAsFile(3);

        assertFails("prices", examineLatest(file));
    }

    @Test
    void refusesPricesFarFromTheLastStoredOnes() {
        String file = latest(REORDERED, ";", i -> i <= 11
                ? reordered(i, "10-Mar-2026").replace(";" + nav(i) + ";", ";9" + nav(i) + ";")
                : reordered(i, "10-Mar-2026"));

        assertFails("recent prices", examineLatest(file));
    }

    @Test
    void refusesADateInTheFuture() {
        String file = latest(REORDERED, ";", i -> reordered(i, i == 1 ? "11-Mar-2026" : "10-Mar-2026"));

        assertFails("dates", examineLatest(file));
    }

    @Test
    void refusesAHistoryFileOutsideTheRangeAsked() {
        String header = BuiltInHeaders.HISTORY.replace(";", ",");
        IntFunction<String> row = i -> String.join(",", "" + i, "Fund " + i, "Direct", "Growth", isin("G", i),
                isin("R", i), nav(i), "10-Mar-2026");
        String file = latest(header, ",", row);
        files.put("a", file);

        assertThat(repair.examine(failed("load-history", input("2026-03-01", "2026-03-10"),
                PermanentStepException.class))).isInstanceOf(RepairOutcome.Proposed.class);
        assertFails("dates", repair.examine(failed("load-history", input("2026-02-01", "2026-03-09"),
                PermanentStepException.class)));
    }

    @Test
    void proposesNothingWithNoStoredDataToCompareWith() {
        files.put("a", file(REORDERED, ";", FUNDS, i -> reordered(i, "10-Mar-2026")));

        assertNotRepairable(repair.examine(failed("load-latest", input(null, null), PermanentStepException.class)));
    }

    // The evidence is written as it is into a web response.
    @Test
    void escapesUntrustedTextInTheEvidence() {
        String header = REORDERED + ";\"}],\\<script>";
        stored.addAll(FUNDS);
        String file = file(header, ";", FUNDS, i -> reordered(i, "10-Mar-2026") + ";x");
        stored.rename(1, "A \"fund\" \\ {name}");

        JsonNode evidence = JsonMapper.shared().readTree(proposed(examineLatest(file)).evidenceJson());

        assertThat(evidence.get("newHeader").asString()).isEqualTo(header);
        assertThat(evidence.get("samples").get(0).get("name").asString()).isEqualTo("A \"fund\" \\ {name}");
    }

    @Test
    void givesNoFileContentOrExceptionMessageAsAReason() {
        String file = renamed().replace("10-Mar-2026", "SECRETDATE");
        model.failure = new ModelRejectedException("SECRETMESSAGE");

        for (String text : List.of(file, "SECRETHEADER\n")) {
            RepairOutcome outcome = examineLatest(text);

            assertNotRepairable(outcome);
            assertThat(outcome.toString()).doesNotContain("SECRET", "Code,Growth", "Fund 1", "INFG");
        }
    }

    @Test
    void readsTheBuiltInHeaderAsTheParserDoes() throws IOException {
        for (NavLayout layout : NavLayout.values()) {
            ParsedNavFile parsed = NavParser.parse(layout, new StringReader(BuiltInHeaders.of(layout) + "\n"));
            assertThat(parsed.dataRows()).isZero();
        }
    }

    private static String share(int i, String factor) {
        return new BigDecimal(nav(i)).multiply(new BigDecimal(factor)).toPlainString();
    }

    private String renamed() {
        return latest(RENAMED, ",", i -> row(",", i, "10-Mar-2026"));
    }

    private String latest(String header, String separator, IntFunction<String> row) {
        stored.addAll(FUNDS);
        return file(header, separator, FUNDS, row);
    }

    private static String file(String header, String separator, int funds, IntFunction<String> row) {
        StringBuilder file = new StringBuilder("\uFEFF").append(header).append("\r\n\r\n");
        for (int i = 1; i <= funds; i++) {
            file.append(row.apply(i)).append("\r\n");
        }
        return file.toString();
    }

    private static String nav(int i) {
        return new BigDecimal(10 + i).add(new BigDecimal("0.01")).toPlainString();
    }

    private static String isin(String kind, int i) {
        return "INF%s%08d".formatted(kind, i);
    }

    private static String row(String separator, int i, String date) {
        return String.join(separator, "" + i, isin("G", i), isin("R", i), "Fund " + i, "Direct", "Growth", nav(i),
                date);
    }

    private static String reordered(int i, String date) {
        return String.join(";", date, nav(i), "" + i, isin("G", i), isin("R", i), "Fund " + i, "Direct", "Growth");
    }

    private static String input(String from, String through) {
        return from == null ? "{\"path\":\"a\"}"
                : "{\"path\":\"a\",\"coversFrom\":\"" + from + "\",\"coversThrough\":\"" + through + "\"}";
    }

    private RepairOutcome examineLatest(String file) {
        files.put("a", file);
        return repair.examine(failed("load-latest", input(null, null), PermanentStepException.class));
    }

    private static FailedStep failed(String step, String input, Class<?> exception) {
        return new FailedStep(UUID.randomUUID(), "marketdata.nav-collection", 1, step, input, exception.getName(),
                Instant.EPOCH);
    }

    private static RepairOutcome.Proposed proposed(RepairOutcome outcome) {
        assertThat(outcome).isInstanceOf(RepairOutcome.Proposed.class);
        return (RepairOutcome.Proposed) outcome;
    }

    private static void assertNotRepairable(RepairOutcome outcome) {
        assertThat(outcome).isInstanceOf(RepairOutcome.NotRepairable.class);
    }

    private static void assertFails(String check, RepairOutcome outcome) {
        assertNotRepairable(outcome);
        String reason = ((RepairOutcome.NotRepairable) outcome).reason();
        assertThat(reason).startsWith("Failed checks: " + check + " (").doesNotContain("),");
    }

    private static ReadingProfile profileOf(RepairOutcome.Proposed proposed) {
        return JsonMapper.shared().readValue(proposed.patchJson(), ReadingProfile.class);
    }

    private List<Repair> repairs() {
        return repairs;
    }

    private NavSource source() {
        return new NavSource() {
            @Override
            public Reader text(String path) {
                return new StringReader(files.get(path));
            }

            @Override
            public NavFile fetchLatest() {
                throw new UnsupportedOperationException();
            }

            @Override
            public NavFile fetchHistory(LocalDate from, LocalDate to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public NavFile fetchPastRange(LocalDate from, LocalDate to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ParsedNavFile read(NavLayout layout, String path) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isOnline() {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isHistoryOnline() {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static class FakeModel implements LanguageModel {

        private final ArrayDeque<String> replies = new ArrayDeque<>();
        private final List<ModelRequest> asked = new ArrayList<>();
        private final List<ModelRequest> discarded = new ArrayList<>();
        private RuntimeException failure;
        private int attempts;

        @Override
        public ModelReply ask(ModelRequest request) {
            attempts++;
            if (failure != null) {
                throw failure;
            }
            asked.add(request);
            return new ModelReply(replies.remove(), "fake", false);
        }

        @Override
        public void discard(ModelRequest request) {
            discarded.add(request);
        }

        @Override
        public ModelState state() {
            throw new UnsupportedOperationException();
        }
    }

    /** Stored prices are those of the file, a day earlier and 0.01 lower. */
    private static class FakeStored implements StoredNavs {

        private final Map<Integer, Fund> funds = new HashMap<>();
        private final Map<Key, BigDecimal> prices = new HashMap<>();

        void addAll(int count) {
            for (int i = 1; i <= count; i++) {
                add(i, STORED_DATE);
            }
        }

        void add(int i, LocalDate date) {
            BigDecimal nav = new BigDecimal(10 + i);
            // In capitals, to tell a stored value from one of the file.
            funds.put(i, new Fund("FUND " + i, "DIRECT", "GROWTH", isin("G", i), isin("R", i), date, nav));
            prices.put(new Key(i, date), nav);
        }

        void rename(int i, String name) {
            Fund fund = funds.get(i);
            funds.put(i, new Fund(name, fund.plan(), fund.option(), fund.isinGrowth(), fund.isinReinvestment(),
                    fund.lastDate(), fund.lastNav()));
        }

        void sameAsFile(int differing) {
            prices.replaceAll((key, value) -> key.schemeCode() <= differing ? value
                    : new BigDecimal(NavRepairTest.nav(key.schemeCode())));
        }

        @Override
        public Map<Integer, Fund> funds(Collection<Integer> schemeCodes) {
            Map<Integer, Fund> found = new HashMap<>(funds);
            found.keySet().retainAll(schemeCodes);
            return found;
        }

        @Override
        public Map<Key, BigDecimal> prices(Collection<Key> keys) {
            Map<Key, BigDecimal> found = new HashMap<>(prices);
            found.keySet().retainAll(keys);
            return found;
        }
    }

    private static class FakeMemory implements RepairMemory {

        private final Map<String, Header> headers = new HashMap<>();

        @Override
        public Optional<Header> find(NavLayout layout, String headerLine) {
            return Optional.ofNullable(headers.get(layout + headerLine));
        }

        @Override
        public void save(NavLayout layout, String headerLine, Header header) {
            headers.put(layout + headerLine, header);
        }
    }

    private static class FakeProfiles implements ReadingProfiles {

        private final List<Map.Entry<UUID, ReadingProfile>> added = new ArrayList<>();
        private boolean existing;

        @Override
        public Optional<ReadingProfile> find(NavLayout layout, String headerLine) {
            return existing ? Optional.of(new ReadingProfile(layout, headerLine, Separator.SEMICOLON,
                    NavDateFormat.ISO, new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8))) : Optional.empty();
        }

        @Override
        public void add(ReadingProfile profile, UUID repairId) {
            added.add(Map.entry(repairId, profile));
        }
    }
}
