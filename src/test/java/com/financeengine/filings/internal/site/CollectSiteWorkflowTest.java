package com.financeengine.filings.internal.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.internal.document.DocumentFiles;
import com.financeengine.filings.internal.document.MemoryDocumentStore;
import com.financeengine.filings.internal.fetch.LocalFetch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.util.unit.DataSize;

/** Made-up site, served from this machine. */
class CollectSiteWorkflowTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final String LISTING = "investor.example/reports";
    private static final String ROBOTS = "investor.example/robots.txt";

    @TempDir
    Path dataDir;

    private final MemorySiteStore sites = new MemorySiteStore();
    private final MemoryDocumentStore documents = new MemoryDocumentStore();
    private LocalFetch web;
    private CollectSiteWorkflow workflow;

    @BeforeEach
    void start() {
        web = new LocalFetch(dataDir, true);
        workflow = workflow();
        entry(SiteVerdict.ALLOWED, null, SiteState.ACTIVE);
    }

    @AfterEach
    void stop() {
        web.close();
    }

    @Test
    void isStartedByTheOwnerOnlyAndNeverRepairedByAi() {
        WorkflowDefinition definition = workflow.definition();

        assertThat(definition.name()).isEqualTo("filings.collect-site");
        assertThat(definition.version()).isEqualTo(1);
        assertThat(definition.schedule()).isEmpty();
        assertThat(definition.aiRepairAllowed()).isFalse();
        assertThat(definition.steps()).extracting(StepDefinition::name).containsExactly("list", "download");
    }

    @Test
    void listsTheDocumentLinksAndStoresThemByHash() throws Exception {
        listing("""
                <a href="/files/a.pdf">A</a> <a href="files/b%20x.XBRL?v=2">B</a> <a href="/files/a.pdf#p2">A</a>
                <a href="/files/c d.zip">C</a> <a href="/about.html">no</a> <a href="https://other.example/o.pdf">no</a>
                <a href="http://investor.example/plain.pdf">no</a> <a href="https://www.nseindia.com/n.pdf">no</a>
                """);
        web.file("investor.example/files/a.pdf", "%PDF a");
        web.file("investor.example/files/b%20x.XBRL?v=2", "<xbrl/>");
        web.file("investor.example/files/c%20d.zip", "PK c");

        Run run = run();

        assertThat(run.listed).contains("\"linksFound\":3", "\"newLinks\":3", "\"outsideApprovedHosts\":3");
        assertThat(run.downloaded).contains("\"stored\":3", "\"waiting\":0", "\"failed\":0");
        assertThat(documents.all()).hasSize(3).allSatisfy(document -> {
            assertThat(document.status()).isEqualTo(DocumentStatus.STORED);
            assertThat(dataDir.resolve(document.sha256())).isRegularFile();
        });
        assertThat(documents.all()).extracting(DocumentRecord::originalName)
                .containsExactly("a.pdf", "b x.XBRL", "c d.zip");
        assertThat(web.requests()).containsExactly(ROBOTS, LISTING, "investor.example/files/a.pdf",
                "investor.example/files/b%20x.XBRL?v=2", "investor.example/files/c%20d.zip");
        assertThat(files()).noneMatch(name -> name.endsWith(".part")).hasSize(3);
    }

    @Test
    void sixRequestsCoverBothStepsAndTheRestWaitForTheNextRun() throws Exception {
        manyDocuments(7);

        Run first = run();

        assertThat(web.requests()).hasSize(6);
        assertThat(first.downloaded).contains("\"stored\":4", "\"waiting\":3");

        Run second = run();

        assertThat(second.listed).contains("\"newLinks\":0");
        assertThat(second.downloaded).contains("\"stored\":3", "\"waiting\":0");
        assertThat(web.requests()).hasSize(11);
        assertThat(documents.all()).hasSize(7);
    }

    @Test
    void aRepeatAsksForNoStoredDocumentAndAddsNothing() throws Exception {
        manyDocuments(2);
        run();
        web.requests().clear();

        run();

        assertThat(web.requests()).containsExactly(ROBOTS, LISTING);
        assertThat(documents.all()).hasSize(2);
        assertThat(files()).hasSize(2);
    }

    @Test
    void aStepRunAgainAfterAKillAddsNoDuplicate() throws Exception {
        manyDocuments(2);
        UUID runId = UUID.randomUUID();
        StepResult listed = list(runId);
        // The list step's work is applied twice, then the download is lost before its writes.
        listed.writes().run();
        listed.writes().run();
        download(runId, listed.outputJson());

        // A new process.
        workflow = workflow();
        download(runId, listed.outputJson()).writes().run();

        assertThat(documents.all()).hasSize(2)
                .allSatisfy(document -> assertThat(document.status()).isEqualTo(DocumentStatus.STORED));
        assertThat(files()).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({"401", "403", "429", "503"})
    void aRefusalBlocksTheEntryKeepsWhatWasStoredAndAsksNothingMore(int status) throws Exception {
        manyDocuments(3);
        web.status("investor.example/files/2.pdf", status);

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);

        assertThat(blocked().state()).isEqualTo(SiteState.BLOCKED);
        assertThat(blocked().blockedReason()).contains("status " + status);
        assertThat(documents.all()).extracting(DocumentRecord::status)
                .containsExactly(DocumentStatus.STORED, DocumentStatus.LISTED, DocumentStatus.LISTED);
        assertThat(web.requests()).hasSize(4);

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);
        assertThat(web.requests()).hasSize(4);
    }

    @ParameterizedTest
    @CsvSource({ROBOTS, LISTING})
    void aRefusalOfTheRobotsOrListingPageBlocksTheEntry(String page) {
        listing("");
        web.status(page, 403);

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);

        assertThat(blocked().state()).isEqualTo(SiteState.BLOCKED);
    }

    @Test
    void aWebPageInPlaceOfADocumentBlocksTheEntry() {
        manyDocuments(2);
        web.page("investor.example/files/1.pdf", "<html>Are you human?</html>");

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);

        assertThat(blocked().state()).isEqualTo(SiteState.BLOCKED);
        assertThat(web.requests()).hasSize(3);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "none, none, ACTIVE",
        "UNCLEAR, none, ACTIVE",
        "FORBIDDEN, 2026-01-01, ACTIVE",
        "ALLOWED, none, BLOCKED"
    })
    void makesNoRequestWithoutAPermittedVerdict(SiteVerdict verdict, LocalDate accepted, SiteState state) {
        manyDocuments(1);
        entry(verdict, accepted, state);

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);

        assertThat(web.requests()).isEmpty();
    }

    @Test
    void anUnclearSiteWithTheRiskAcceptedIsFetched() throws Exception {
        manyDocuments(1);
        entry(SiteVerdict.UNCLEAR, LocalDate.of(2026, 1, 1), SiteState.ACTIVE);

        assertThat(run().downloaded).contains("\"stored\":1");
    }

    @Test
    void makesNoRequestWithoutAnEntryOrWithScrapingOff() {
        manyDocuments(1);
        assertThatThrownBy(() -> step(0, UUID.randomUUID(), input(UUID.randomUUID())))
                .isInstanceOf(PermanentStepException.class);
        web.close();
        web = new LocalFetch(dataDir, false);
        workflow = workflow();

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);
        assertThat(web.requests()).isEmpty();
    }

    @Test
    void anEntryChangedBetweenTheStepsStopsTheDownload() throws Exception {
        manyDocuments(2);
        UUID runId = UUID.randomUUID();
        StepResult listed = list(runId);
        listed.writes().run();
        entry(null, null, SiteState.ACTIVE);

        assertThatThrownBy(() -> download(runId, listed.outputJson())).isInstanceOf(PermanentStepException.class);

        assertThat(web.requests()).containsExactly(ROBOTS, LISTING);
    }

    @Test
    void aFailedDocumentDoesNotStopTheOthersAndGoesToTheBackOfTheQueue() throws Exception {
        manyDocuments(5);
        web.status("investor.example/files/1.pdf", 500);

        Run first = run();

        assertThat(first.downloaded).contains("\"stored\":3", "\"failed\":1", "\"waiting\":1");
        assertThat(documents.all().getFirst().problem()).contains("status 500");

        web.requests().clear();
        run();

        assertThat(web.requests()).containsExactly(ROBOTS, LISTING, "investor.example/files/5.pdf",
                "investor.example/files/1.pdf");
        assertThat(blocked().state()).isEqualTo(SiteState.ACTIVE);
    }

    @Test
    void whatRobotsForbidsIsNotFetched() throws Exception {
        manyDocuments(2);
        web.file(ROBOTS, "User-agent: *\nDisallow: /*.pdf$\n");

        Run run = run();

        assertThat(run.downloaded).contains("\"stored\":0", "\"failed\":2");
        assertThat(web.requests()).containsExactly(ROBOTS, LISTING);
    }

    @Test
    void aCrawlDelayTooLongToHonourEndsTheRunKeepingNothingBack() {
        twoHosts();
        web.file("files.example/robots.txt", "User-agent: *\nCrawl-delay: 100\n");

        assertThatThrownBy(this::run).isInstanceOf(PermanentStepException.class);

        assertThat(web.requests()).containsExactly(ROBOTS, LISTING, "files.example/robots.txt");
        assertThat(documents.all().getFirst().problem()).contains("60 seconds");
        assertThat(blocked().state()).isEqualTo(SiteState.ACTIVE);
    }

    @Test
    void anUnreadableRobotsFileLeavesThatHostsDocumentsAloneAndFetchesTheOthers() throws Exception {
        twoHosts();
        web.status("files.example/robots.txt", 500);

        Run run = run();

        assertThat(run.downloaded).contains("\"stored\":1", "\"failed\":1", "\"waiting\":1");
        assertThat(web.requests()).containsExactly(ROBOTS, LISTING, "files.example/robots.txt",
                "investor.example/3.pdf");
    }

    private void twoHosts() {
        sites.save(new Site(COMPANY, "https://" + LISTING, List.of("files.example"), null, null, null,
                SiteVerdict.ALLOWED, null, SiteState.ACTIVE, null));
        listing("<a href=\"https://files.example/1.pdf\">1</a><a href=\"https://files.example/2.pdf\">2</a>"
                + "<a href=\"/3.pdf\">3</a>");
        web.file("investor.example/3.pdf", "%PDF 3");
    }

    @Test
    void saysSoWhenThePageHasNoLinks() throws Exception {
        listing("<script>build()</script>");

        Run run = run();

        assertThat(run.listed).contains("\"linksFound\":0", "No document links");
    }

    @Test
    void aDirectAddressGivenByTheOwnerIsFetched() throws Exception {
        listing("");
        documents.addListed(COMPANY, "https://investor.example/files/direct.pdf", "direct.pdf", Instant.now());
        web.file("investor.example/files/direct.pdf", "%PDF d");

        assertThat(run().downloaded).contains("\"stored\":1");
    }

    @Test
    void removesPartFilesThatAKillLeftBehind() throws Exception {
        listing("");
        Path old = Files.writeString(dataDir.resolve("download-1.part"), "x");
        Files.setLastModifiedTime(old, FileTime.from(Instant.now().minus(Duration.ofHours(2))));
        Path fresh = Files.writeString(dataDir.resolve("download-2.part"), "x");

        run();

        assertThat(old).doesNotExist();
        assertThat(fresh).exists();
    }

    private record Run(String listed, String downloaded) {
    }

    private CollectSiteWorkflow workflow() {
        return new CollectSiteWorkflow(web.fetcher(), sites, documents,
                new DocumentFiles(dataDir, DataSize.ofMegabytes(80), Clock.systemUTC()),
                TransactionOperations.withoutTransaction(), Clock.systemUTC());
    }

    private Run run() throws Exception {
        UUID runId = UUID.randomUUID();
        StepResult listed = list(runId);
        listed.writes().run();
        StepResult downloaded = download(runId, listed.outputJson());
        downloaded.writes().run();
        return new Run(listed.outputJson(), downloaded.outputJson());
    }

    private StepResult list(UUID runId) throws Exception {
        return step(0, runId, input(COMPANY));
    }

    private StepResult download(UUID runId, String input) throws Exception {
        return step(1, runId, input);
    }

    private StepResult step(int index, UUID runId, String input) throws Exception {
        StepDefinition step = workflow.definition().steps().get(index);
        return step.handler().execute(new StepContext(runId, step.name(), 1, runId + ":" + step.name(), input));
    }

    private static String input(UUID companyId) {
        return "{\"companyId\":\"" + companyId + "\"}";
    }

    private void entry(SiteVerdict verdict, LocalDate accepted, SiteState state) {
        sites.save(new Site(COMPANY, "https://" + LISTING, List.of(), null, null, null, verdict, accepted, state,
                null));
    }

    private Site blocked() {
        return sites.site(COMPANY).orElseThrow();
    }

    private void listing(String html) {
        web.page(LISTING, html);
    }

    private void manyDocuments(int count) {
        listing(IntStream.rangeClosed(1, count)
                .mapToObj(i -> "<a href=\"/files/" + i + ".pdf\">" + i + "</a>")
                .collect(Collectors.joining()));
        IntStream.rangeClosed(1, count)
                .forEach(i -> web.file("investor.example/files/" + i + ".pdf", "%PDF " + i));
    }

    private List<String> files() throws IOException {
        try (Stream<Path> paths = Files.list(dataDir)) {
            return paths.map(path -> path.getFileName().toString()).toList();
        }
    }
}
