package com.financeengine.interestseval;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.CompanyTopics;
import com.financeengine.interests.api.GraphAdmin;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.Interests;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.SuggestionList;
import com.financeengine.interests.api.SuggestionMethod;
import com.financeengine.interests.api.Suggestions;
import com.financeengine.interests.internal.suggest.GraphPaths;
import com.financeengine.interests.internal.suggest.JavaPaths;
import com.financeengine.interests.internal.suggest.TopicPath;
import com.financeengine.interests.internal.topics.ItemTopics;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The four measures of RFC 0008, on made-up data with fixed seeds, written to
 * {@code docs/research/interest-evaluation.md}. Not named as a test, so that no build runs it:
 * {@code scripts/evaluate-interests.ps1} does.
 */
@DatabaseTest
@Import(StandIns.class)
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "NEO4J_HOME", matches = ".+")
@EnabledIfSystemProperty(named = "neo4j.test.wipe", matches = "true")
class InterestEvaluation {

    private static final Path REPORT = Path.of("docs", "research", "interest-evaluation.md");

    private static final int OWNERS = 200;
    private static final long FIRST_OWNER_SEED = 1000;
    private static final long COMPANY_SEED = 42;
    // Chosen before the ranking was changed, and not run until the change was settled.
    private static final long HELD_OUT_OWNER_SEED = 20_000;
    private static final long HELD_OUT_COMPANY_SEED = 99;
    private static final long AGREEMENT_SEED = 7;
    private static final long RECOVERY_SEED = 11;
    private static final long SPEED_SEED = 13;
    private static final int SIMULATED_COMPANIES = 200;
    // What this evaluation printed while dismissals were still subtracted from a topic's strength, on
    // 2027-01-01. Not measured again: that ranking is gone. By seeds, then by checkpoint: precision@10,
    // hint only, list length, share of shown liked in non-empty lists, owners shown nothing.
    private static final List<List<List<String>>> BEFORE = List.of(
            List.of(List.of("0.31", "0.31", "4.38", "0.83", "0"), List.of("0.32", "0.31", "6.04", "0.63", "16"),
                    List.of("0.27", "0.22", "5.95", "0.50", "49"), List.of("0.18", "0.10", "3.84", "0.52", "107")),
            List.of(List.of("0.31", "0.31", "4.65", "0.80", "0"), List.of("0.32", "0.31", "6.36", "0.62", "9"),
                    List.of("0.29", "0.24", "6.36", "0.51", "37"), List.of("0.21", "0.11", "4.49", "0.52", "94")));
    private static final List<Integer> CHECKPOINTS = List.of(0, 10, 25, 50);
    private static final int ACTIONS_A_DAY = 5;
    private static final int GRAPHS = 500;
    private static final int RECOVERIES = 5;
    private static final int SPEED_EACH = 2500;
    private static final int TIMED_CALLS = 200;
    private static final int WARM_UP_CALLS = 30;
    private static final int REBUILDS = 10;

    @DynamicPropertySource
    static void graphOn(DynamicPropertyRegistry properties) {
        properties.add("finance.interests.graph.enabled", () -> "true");
        properties.add("finance.interests.graph.uri", () -> NeoServer.URI);
        properties.add("finance.interests.graph.password", () -> System.getenv("NEO4J_PASSWORD"));
    }

    @Autowired
    private ApplicationContext context;
    @Autowired
    private Interests interests;
    @Autowired
    private Suggestions suggestions;
    @Autowired
    private CompanyTopics companyTopics;
    @Autowired
    private GraphAdmin graphAdmin;
    @Autowired
    private ItemTopics itemTopics;
    @Autowired
    private TopicCatalogue catalogue;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private StandIns.MadeUpCompanies companies;
    @Autowired
    private StandIns.MadeUpFunds funds;
    @Autowired
    private StandIns.EvaluationClock clock;

    private final StringBuilder report = new StringBuilder();
    private int graphDifferences;
    private long activityLost;
    private final List<Seeds> learning = new ArrayList<>();
    /** Median milliseconds of a company list, by where the paths came from. */
    private final Map<SuggestionMethod, Double> companyMedians = new HashMap<>();

    @Test
    void measures() {
        String password = System.getenv("NEO4J_PASSWORD");
        assertThat(password != null && !password.isBlank()).as("NEO4J_PASSWORD is set").isTrue();
        loop().stop();

        try (NeoServer neo = new NeoServer(Path.of(System.getenv("NEO4J_HOME")))) {
            header();
            learning();
            neo.start();
            agreement();
            recovery(neo);
            speed();
            limits();
        }
        write();
        assertThat(graphDifferences).as("graphs whose paths differ").isZero();
        assertThat(activityLost).as("activity rows lost").isZero();
    }

    // Learning

    private record Reading(double learned, double learnedShown, double learnedLength, double hintOnly,
            double hintOnlyShown, double hintOnlyLength, double random) {
    }

    private record Toggle(int after, ActivityKind kind, ItemRef item) {
    }

    private record Seeds(String name, long firstOwner, long companies, Map<Integer, List<Reading>> readings,
            int actionsNotTaken) {
    }

    private void learning() {
        learning.add(simulate("Original seeds", FIRST_OWNER_SEED, COMPANY_SEED));
        learning.add(simulate("Held-out seeds", HELD_OUT_OWNER_SEED, HELD_OUT_COMPANY_SEED));
        learningIntroduction();
        learning.forEach(this::learningReport);
        comparison();
    }

    private Seeds simulate(String name, long firstOwner, long companySeed) {
        companies.holds(SIMULATED_COMPANIES);
        List<List<String>> tags = MadeUpData.tags(new Random(companySeed), SIMULATED_COMPANIES);
        tag(tags);
        Map<String, List<String>> topicsOf = IntStream.range(0, SIMULATED_COMPANIES).boxed()
                .collect(Collectors.toMap(i -> StandIns.MadeUpCompanies.company(i).id().toString(), tags::get));

        Map<Integer, List<Reading>> readings = new HashMap<>();
        int notTaken = 0;
        for (int number = 0; number < OWNERS; number++) {
            SimulatedOwner owner = new SimulatedOwner(firstOwner + number);
            Set<String> liked = topicsOf.entrySet().stream()
                    .filter(item -> item.getValue().stream().anyMatch(owner.taste()::contains))
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toSet());
            notTaken += owner(owner, liked, topicsOf.keySet(), readings);
        }
        return new Seeds(name, firstOwner, companySeed, readings, notTaken);
    }

    /** @return the actions that could not be taken as nothing was shown */
    private int owner(SimulatedOwner owner, Set<String> liked, Set<String> all,
            Map<Integer, List<Reading>> readings) {
        hint(owner.hint());
        List<Toggle> toggles = new ArrayList<>();
        Map<Integer, List<String>> learned = new HashMap<>();
        Map<Integer, Set<String>> setAside = new HashMap<>();
        Set<String> aside = new HashSet<>();
        int empty = 0;
        List<String> shown = shown();
        learned.put(0, shown);
        setAside.put(0, Set.of());
        for (int action = 1; action <= CHECKPOINTS.getLast(); action++) {
            if (shown.isEmpty()) {
                empty++;
            } else {
                String id = shown.get(owner.chooses(shown.size()));
                ActivityKind kind = owner.actsOn(liked.contains(id));
                ItemRef item = new ItemRef(ItemType.COMPANY, id);
                interests.record(kind, item);
                learn();
                if (kind != ActivityKind.OPENED) {
                    toggles.add(new Toggle(action, kind, item));
                    aside.add(id);
                }
                shown = shown();
            }
            if (action % ACTIONS_A_DAY == 0) {
                clock.pass(86_400);
                learn();
                shown = shown();
            }
            if (CHECKPOINTS.contains(action)) {
                learned.put(action, shown);
                setAside.put(action, Set.copyOf(aside));
            }
        }

        // The hint alone: the same items saved and dismissed, but nothing learned from them.
        hint(owner.hint());
        int replayed = 0;
        for (int checkpoint : CHECKPOINTS) {
            while (replayed < toggles.size() && toggles.get(replayed).after() <= checkpoint) {
                interests.record(toggles.get(replayed).kind(), toggles.get(replayed).item());
                replayed++;
            }
            List<String> hintOnly = shown();
            List<String> mine = learned.get(checkpoint);
            readings.computeIfAbsent(checkpoint, any -> new ArrayList<>()).add(new Reading(
                    Measures.precisionAt10(mine, liked), share(mine, liked), mine.size(),
                    Measures.precisionAt10(hintOnly, liked), share(hintOnly, liked), hintOnly.size(),
                    Measures.randomPrecision(all, liked, setAside.get(checkpoint))));
        }
        return empty;
    }

    private static double share(List<String> shown, Set<String> liked) {
        return shown.isEmpty() ? 0 : (double) shown.stream().filter(liked::contains).count() / shown.size();
    }

    private void hint(String topic) {
        interests.reset();
        clock.reset();
        interests.setHint(List.of(topic));
        learn();
    }

    private List<String> shown() {
        return suggestions.top(ItemType.COMPANY, 10).items().stream().map(found -> found.item().id()).toList();
    }

    private void learningIntroduction() {
        line("## 1. Learning (simulated)");
        line("");
        line("%d simulated owners over %d made-up companies, each with one topic or, for two in five, two of the "
                .formatted(OWNERS, SIMULATED_COMPANIES)
                + MadeUpData.TOPICS.size() + " topics. An owner likes any company with one of three hidden topics, "
                + "hints at one of the three, then acts on a company picked evenly from those shown, at most ten: "
                + "a liked one is saved or opened (half each), another is dismissed, and one judgement in five is "
                + "the wrong way round. " + ACTIONS_A_DAY + " actions make a day.");
        line("");
        line("Precision@10 is the liked companies among the ten places, out of ten: an empty place is a miss. "
                + "Mean over the owners. All three lists leave out the same saved and dismissed companies. "
                + "\"Hint only\" ranks by the hint and learns nothing; \"random\" is the expected value of ten "
                + "picked at random. Saved and dismissed companies leave the lists, so fewer liked ones remain "
                + "to be found as actions go on: compare the columns of a row rather than one row with another.");
        line("");
        line("A list holds at most 3 companies of a topic, so it is often shorter than ten. The share of shown "
                + "that is liked is averaged over the lists that are not empty only, so read it beside the "
                + "owners shown nothing.");
        line("");
    }

    private void learningReport(Seeds seeds) {
        Map<Integer, List<Reading>> readings = seeds.readings();
        line("### %s (owners %d to %d, companies %d)".formatted(seeds.name(), seeds.firstOwner(),
                seeds.firstOwner() + OWNERS - 1, seeds.companies()));
        line("");
        line("| Actions | Learned, precision@10 (simulated) | Hint only (simulated) | Random (simulated) |");
        line("|---|---|---|---|");
        CHECKPOINTS.forEach(checkpoint -> line("| %d | %s | %s | %s |".formatted(checkpoint,
                mean(readings.get(checkpoint), Reading::learned), mean(readings.get(checkpoint), Reading::hintOnly),
                mean(readings.get(checkpoint), Reading::random))));
        line("");
        line("| Actions | Learned: list length | Learned: share of shown liked (non-empty lists) "
                + "| Hint only: list length | Hint only: share of shown liked (non-empty lists) |");
        line("|---|---|---|---|---|");
        CHECKPOINTS.forEach(checkpoint -> line("| %d | %s | %s | %s | %s |".formatted(checkpoint,
                mean(readings.get(checkpoint), Reading::learnedLength),
                mean(nonEmpty(readings.get(checkpoint), Reading::learnedLength), Reading::learnedShown),
                mean(readings.get(checkpoint), Reading::hintOnlyLength),
                mean(nonEmpty(readings.get(checkpoint), Reading::hintOnlyLength), Reading::hintOnlyShown))));
        line("");
        line("| Actions | Learned: owners shown nothing | Hint only: owners shown nothing |");
        line("|---|---|---|");
        CHECKPOINTS.forEach(checkpoint -> line("| %d | %d of %d | %d of %d |".formatted(checkpoint,
                count(readings.get(checkpoint), r -> r.learnedLength() == 0), OWNERS,
                count(readings.get(checkpoint), r -> r.hintOnlyLength() == 0), OWNERS)));
        line("");
        List<Reading> last = readings.get(CHECKPOINTS.getLast());
        line("After %d actions, owner by owner (simulated): learned was better than hint only for %d, the same "
                .formatted(CHECKPOINTS.getLast(), count(last, r -> r.learned() > r.hintOnly()))
                + "for %d and worse for %d; it was no better than random for %d. Actions not taken because "
                        .formatted(count(last, r -> r.learned() == r.hintOnly()),
                                count(last, r -> r.learned() < r.hintOnly()),
                                count(last, r -> r.learned() <= r.random()))
                + "nothing was shown: %d of %d.".formatted(seeds.actionsNotTaken(),
                        OWNERS * CHECKPOINTS.getLast()));
        line("");
    }

    private void comparison() {
        line("### Before and after the change to dismissals");
        line("");
        line("Until 2027-01-01 a dismissal was subtracted from a topic's strength, which could reach zero; now it "
                + "only scales the strength down (RFC 0008, section 3). Each cell is before / now, with the same "
                + "simulated owners and companies. \"Hint only\" changes too, as it leaves out what the learning "
                + "run saved and dismissed.");
        line("");
        line("The \"before\" figures were recorded from an earlier run of the old rule on "
                + "2027-01-01, are copied into the evaluation as constants and cannot be "
                + "reproduced by the script, which measures only the \"now\" figures. The held-out "
                + "\"before\" rows come from that same run: the evaluation, already extended with "
                + "the held-out seeds, run with the ranking code as it was before the change.");
        line("");
        line("| Seeds | Actions | Precision@10 | Hint only | List length | Share of shown liked (non-empty lists) "
                + "| Owners shown nothing |");
        line("|---|---|---|---|---|---|---|");
        for (int set = 0; set < learning.size(); set++) {
            for (int i = 0; i < CHECKPOINTS.size(); i++) {
                List<Reading> now = learning.get(set).readings().get(CHECKPOINTS.get(i));
                List<String> before = BEFORE.get(set).get(i);
                line("| %s | %d | %s / %s | %s / %s | %s / %s | %s / %s | %s / %d |".formatted(
                        learning.get(set).name(), CHECKPOINTS.get(i),
                        before.get(0), mean(now, Reading::learned),
                        before.get(1), mean(now, Reading::hintOnly),
                        before.get(2), mean(now, Reading::learnedLength),
                        before.get(3), mean(nonEmpty(now, Reading::learnedLength), Reading::learnedShown),
                        before.get(4), count(now, r -> r.learnedLength() == 0)));
            }
        }
        line("");
    }

    private static List<Reading> nonEmpty(List<Reading> readings, Function<Reading, Double> length) {
        return readings.stream().filter(reading -> length.apply(reading) > 0).toList();
    }

    private static long count(List<Reading> readings, java.util.function.Predicate<Reading> holds) {
        return readings.stream().filter(holds).count();
    }

    private static String mean(List<Reading> readings, Function<Reading, Double> value) {
        return number(Measures.mean(readings.stream().map(value).toList()));
    }

    // Agreement

    private void agreement() {
        Random random = new Random(AGREEMENT_SEED);
        interests.reset();
        long paths = 0;
        long related = 0;
        int items = 0;
        for (int graph = 0; graph < GRAPHS; graph++) {
            int count = 1 + random.nextInt(60);
            companies.holds(count);
            List<List<String>> tags = MadeUpData.tags(random, count).stream()
                    // Some companies are untagged.
                    .map(topics -> random.nextDouble() < 0.1 ? List.<String>of() : topics)
                    .toList();
            tag(tags);
            funds.funds = MadeUpData.funds(random, random.nextInt(61));
            rebuild();

            List<String> shuffled = new ArrayList<>(MadeUpData.TOPICS);
            Collections.shuffle(shuffled, random);
            Set<String> interested = Set.copyOf(shuffled.subList(0, random.nextInt(7)));
            List<TaggedItem> all = allItems();
            List<TopicPath> java = new JavaPaths(all, catalogue).paths(interested);
            List<TopicPath> neo = graphPaths().paths(interested)
                    .orElseThrow(() -> new IllegalStateException("The graph gave no paths"));
            if (!tally(java).equals(tally(neo))) {
                graphDifferences++;
            }
            items += all.size();
            paths += java.size();
            related += java.stream().filter(path -> !path.itemTopic().equals(path.viaTopic())).count();
        }
        line("## 2. Agreement of the Neo4j and Java paths");
        line("");
        line("%d generated graphs (seed %d), each of 1 to 60 made-up companies, 0 to 60 made-up funds and 0 to 6 "
                .formatted(GRAPHS, AGREEMENT_SEED)
                + "topics of interest, each written to Neo4j and searched both ways. Paths are compared with "
                + "their links' bases, order aside.");
        line("");
        line("| Measure | Result |");
        line("|---|---|");
        line("| Graphs | %d |".formatted(GRAPHS));
        line("| Items in them, summed | %d |".formatted(items));
        line("| Paths compared, summed | %d (%d through a related topic) |".formatted(paths, related));
        line("| Graphs that differ (target 0) | %d |".formatted(graphDifferences));
        line("");
    }

    private static Map<TopicPath, Long> tally(List<TopicPath> paths) {
        return paths.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    // Recovery

    private record Recovery(double up, double matched, long kept, long lost, boolean same) {
    }

    private void recovery(NeoServer neo) {
        Random random = new Random(RECOVERY_SEED);
        companies.holds(SIMULATED_COMPANIES);
        tag(MadeUpData.tags(random, SIMULATED_COMPANIES));
        funds.funds = MadeUpData.funds(random, 100);
        interests.reset();
        clock.followSystem();
        interests.setHint(MadeUpData.TOPICS.subList(0, 3));
        learn();

        List<Recovery> recoveries = new ArrayList<>();
        int acted = 0;
        loop().start();
        for (int round = 0; round < RECOVERIES; round++) {
            awaitGraph();
            long before = activityRows();
            neo.kill();
            // 3 saves, 3 dismissals and 4 opens, each of a company not acted on before.
            for (int action = 0; action < 10; action++) {
                ActivityKind kind = action < 3 ? ActivityKind.SAVED
                        : action < 6 ? ActivityKind.DISMISSED : ActivityKind.OPENED;
                interests.record(kind, new ItemRef(ItemType.COMPANY,
                        StandIns.MadeUpCompanies.company(acted++).id().toString()));
                learn();
            }
            assertThat(suggestions.top(ItemType.COMPANY, 10).method()).isEqualTo(SuggestionMethod.SIMPLE);
            List<String> wanted = lists();
            // Long enough for the sync to have tried and found the server gone.
            sleep(7_000 + round * 5_000L);
            neo.wipeGraph();

            long started = System.nanoTime();
            neo.start();
            double up = seconds(started);
            awaitGraph();
            double matched = seconds(started);
            long kept = activityRows();
            recoveries.add(new Recovery(up, matched, kept, before + 10 - kept, lists().equals(wanted)));
            activityLost += before + 10 - kept;
        }
        loop().stop();

        line("## 3. Recovery (Neo4j killed and its graph deleted)");
        line("");
        line("%d times: the server's processes are killed, 10 actions are taken while it is down, the graph's "
                .formatted(RECOVERIES)
                + "files are deleted and the server is started again, with the application's own sync loop "
                + "running. Made-up data (seed %d): %d companies and 100 funds. Time runs from the start command "
                        .formatted(RECOVERY_SEED, SIMULATED_COMPANIES)
                + "until suggestions come from the graph again.");
        line("");
        line("| Run | Server accepts connections (s) | Graph used again (s) | Activity rows lost (target 0) "
                + "| Lists as before |");
        line("|---|---|---|---|---|");
        for (int i = 0; i < recoveries.size(); i++) {
            Recovery r = recoveries.get(i);
            line("| %d | %s | %s | %d of %d | %s |".formatted(i + 1, short1(r.up()), short1(r.matched()), r.lost(),
                    r.kept() + r.lost(), r.same() ? "yes" : "no"));
        }
        line("");
        line("Median time to use the graph again: %s s; longest: %s s. This includes the server's own start and "
                .formatted(short1(Measures.percentile(recoveries.stream().map(Recovery::matched).toList(), 50)),
                        short1(recoveries.stream().mapToDouble(Recovery::matched).max().orElseThrow()))
                + "the application's wait of up to 30 s after a failed attempt and 5 s between turns. "
                + "Suggestions kept coming from the Java paths meanwhile. \"Lists as before\" compares the "
                + "company and fund suggestions from the graph with those from Java while the server was down.");
        line("");
    }

    /** What both lists hold and why, but not how the paths were found. */
    private List<String> lists() {
        return Stream.of(ItemType.values())
                .flatMap(type -> suggestions.top(type, 20).items().stream())
                .map(Suggestion::toString)
                .toList();
    }

    /** Asks for suggestions only, which does not hurry or delay the sync. */
    private void awaitGraph() {
        long started = System.nanoTime();
        while (suggestions.top(ItemType.COMPANY, 10).method() != SuggestionMethod.GRAPH) {
            assertThat(seconds(started)).as("seconds waited for the graph").isLessThan(180);
            sleep(100);
        }
    }

    private long activityRows() {
        return jdbc.sql("select count(*) from interests.activity").query(Long.class).single();
    }

    // Speed

    private void speed() {
        Random random = new Random(SPEED_SEED);
        interests.reset();
        clock.stopNow();
        companies.holds(SPEED_EACH);
        tag(MadeUpData.tags(random, SPEED_EACH));
        funds.funds = MadeUpData.funds(random, SPEED_EACH);
        assertThat(itemTopics.funds()).hasSize(SPEED_EACH);
        interests.setHint(MadeUpData.TOPICS.subList(0, 5));
        List<Integer> picked = new ArrayList<>(IntStream.range(0, SPEED_EACH).boxed().toList());
        Collections.shuffle(picked, random);
        for (int action = 0; action < 140; action++) {
            ActivityKind kind = action < 20 ? ActivityKind.SAVED
                    : action < 40 ? ActivityKind.DISMISSED : ActivityKind.OPENED;
            interests.record(kind, new ItemRef(ItemType.COMPANY,
                    StandIns.MadeUpCompanies.company(picked.get(action)).id().toString()));
        }
        learn();

        List<Double> rebuilds = new ArrayList<>();
        for (int i = 0; i < REBUILDS; i++) {
            long started = System.nanoTime();
            rebuild();
            rebuilds.add(seconds(started) * 1000);
            assertThat(suggestions.top(ItemType.COMPANY, 10).method()).isEqualTo(SuggestionMethod.GRAPH);
        }
        List<String> graphRows = new ArrayList<>();
        graphRows.add(timed(ItemType.COMPANY, SuggestionMethod.GRAPH));
        graphRows.add(timed(ItemType.FUND, SuggestionMethod.GRAPH));

        List<Double> driftChecks = new ArrayList<>();
        boolean readBack = true;
        for (int i = 0; i < REBUILDS; i++) {
            clock.pass(600);
            long started = System.nanoTime();
            tick();
            driftChecks.add(seconds(started) * 1000);
            // A turn with nothing due returns at once; reading 5,000 items back cannot.
            assertThat(driftChecks.getLast()).as("drift check, ms").isGreaterThan(20);
            readBack &= interests.profile().graph().state() == GraphState.IN_SYNC;
        }
        // A new revision that is not synced, so that the paths are found in Java.
        learn();

        line("## 4. Speed with 5,000 items");
        line("");
        line("%d made-up companies and %d made-up funds (seed %d), a hint of 5 topics and 140 actions. Times are "
                .formatted(SPEED_EACH, SPEED_EACH, SPEED_SEED)
                + "of the whole call in one process with PostgreSQL and Neo4j on the same machine, one call at "
                + "a time, %d calls after %d to warm up. Companies, funds and fund ranking come from memory, so "
                        .formatted(TIMED_CALLS, WARM_UP_CALLS)
                + "reading them is not in these times.");
        line("");
        line("| Suggestions | Paths from | Median (ms) | p95 (ms) | Longest (ms) |");
        line("|---|---|---|---|---|");
        graphRows.forEach(this::line);
        line(timed(ItemType.COMPANY, SuggestionMethod.SIMPLE));
        line(timed(ItemType.FUND, SuggestionMethod.SIMPLE));
        line("");
        line("| Graph work | Times | Median (ms) | p95 (ms) | Longest (ms) |");
        line("|---|---|---|---|---|");
        line("| Rebuild: build the content, delete and write all | %d | %s |".formatted(REBUILDS,
                spread(rebuilds)));
        line("| Drift check: build the content, read the graph back | %d | %s |".formatted(REBUILDS,
                spread(driftChecks)));
        line("");
        line("The drift checks %s within the application's 5 s read limit."
                .formatted(readBack ? "all finished" : "did NOT all finish"));
        line("");
    }

    private String timed(ItemType type, SuggestionMethod method) {
        List<Double> times = new ArrayList<>();
        for (int call = 0; call < WARM_UP_CALLS + TIMED_CALLS; call++) {
            long started = System.nanoTime();
            SuggestionList found = suggestions.top(type, 10);
            double taken = seconds(started) * 1000;
            assertThat(found.method()).isEqualTo(method);
            assertThat(found.items()).isNotEmpty();
            if (call >= WARM_UP_CALLS) {
                times.add(taken);
            }
        }
        if (type == ItemType.COMPANY) {
            companyMedians.put(method, Measures.percentile(times, 50));
        }
        return "| %s | %s | %s |".formatted(type == ItemType.COMPANY ? "Companies" : "Funds",
                method == SuggestionMethod.GRAPH ? "Neo4j" : "Java", spread(times));
    }

    private static String spread(List<Double> times) {
        return "%s | %s | %s".formatted(short1(Measures.percentile(times, 50)),
                short1(Measures.percentile(times, 95)), short1(Measures.percentile(times, 100)));
    }

    // The report

    private void header() {
        var machine = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        line("# Evaluation of the interest suggestions (RFC 0008)");
        line("");
        line("Written by `scripts/evaluate-interests.ps1` on " + LocalDate.now() + "; do not edit by hand. All "
                + "data is made up. The application's own learning, ranking, storage and graph sync are measured; "
                + "the companies, funds, fund ranking and time are stand-ins.");
        line("");
        line("Machine: %s, %d logical processors, %d GB of memory, Java %s, PostgreSQL %s, Neo4j %s."
                .formatted(System.getProperty("os.name"), machine.getAvailableProcessors(),
                        Math.round(machine.getTotalMemorySize() / 1e9), System.getProperty("java.version"),
                        jdbc.sql("show server_version").query(String.class).single(),
                        Path.of(System.getenv("NEO4J_HOME")).getFileName().toString()
                                .replace("neo4j-community-", "")));
        line("");
    }

    private void limits() {
        line("## Limits");
        line("");
        line("- The learning figures are simulated. The simulated owner's taste is made of the same topics the "
                + "ranker uses, and companies are tagged without error, so they show that learning works as "
                + "designed, not that a real person would like the list.");
        line("- The behaviour of the owner (three tastes, even choice among those shown, one wrong judgement in "
                + "five) is assumed. Other assumptions give other figures.");
        line("- Learning was simulated on companies only, with " + SIMULATED_COMPANIES + " of them. The app "
                + "holds far fewer today, and with few companies the lists are much shorter.");
        line("- The shortlist signal and decay over long gaps are not simulated.");
        line(earlyLead());
        line("- The change to dismissals has a cost: after actions, a smaller share of what is shown is liked than "
                + "before (see the comparison above). A topic liked once by mistake now stays at a low share "
                + "instead of being wiped out. And where only one topic has a strength, dismissals no longer lower "
                + "its companies' match; only the dismissed ones are hidden.");
        line("- The low precision@10 at the start comes mostly from short lists, not wrong ones: the limit of 3 "
                + "per topic leaves places empty, and an empty place is a miss.");
        line("- The simulated owner never sets a new hint or undoes a dismissal, so a list that empties stays "
                + "empty to the end of the run.");
        double neo4j = companyMedians.get(SuggestionMethod.GRAPH);
        double java = companyMedians.get(SuggestionMethod.SIMPLE);
        line("- Neo4j is %s than Java here: a median of %s ms against %s ms for a company list."
                .formatted(neo4j > java ? "slower" : "not slower", short1(neo4j), short1(java)));
        line("- Agreement covers generated links among the topics of one topic file.");
        line("- Recovery and speed were measured on one machine, with whatever else it was doing. They are not "
                + "a load test: one user, one call at a time.");
    }

    private String earlyLead() {
        return "- At 10 actions learning is barely ahead of the hint alone: " + learning.stream()
                .map(seeds -> "%s against %s (%s)".formatted(mean(seeds.readings().get(10), Reading::learned),
                        mean(seeds.readings().get(10), Reading::hintOnly),
                        seeds.name().toLowerCase(Locale.ROOT)))
                .collect(Collectors.joining(", ")) + ".";
    }

    private void write() {
        try {
            Files.writeString(REPORT, report.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println(report);
    }

    private void line(String text) {
        report.append(text).append('\n');
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String short1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // The application's parts that no contract reaches

    private void tag(List<List<String>> tags) {
        for (int i = 0; i < tags.size(); i++) {
            companyTopics.replace(StandIns.MadeUpCompanies.company(i).id(), tags.get(i));
        }
    }

    /** What the event relay, off in tests, would deliver. */
    private void learn() {
        context.getBean("interestsLearn", EventHandler.class).handle(new Event(UUID.randomUUID(),
                "interests.changed", 1, "owner", "{}", "evaluation", clock.instant()));
    }

    private List<TaggedItem> allItems() {
        return Stream.concat(itemTopics.companies().stream(), itemTopics.funds().stream()).toList();
    }

    private GraphPaths graphPaths() {
        return context.getBean("suggestionGraph", GraphPaths.class);
    }

    private SmartLifecycle loop() {
        return context.getBean("graphLoop", SmartLifecycle.class);
    }

    /** One turn of the sync loop, by hand while the loop is stopped. */
    private void tick() {
        ReflectionTestUtils.invokeMethod(context.getBean("suggestionGraph"), "tick");
    }

    private void rebuild() {
        graphAdmin.rebuild();
        tick();
    }

    private static double seconds(long since) {
        return (System.nanoTime() - since) / 1e9;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
