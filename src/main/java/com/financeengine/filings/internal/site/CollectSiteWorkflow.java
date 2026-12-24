package com.financeengine.filings.internal.site;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.internal.document.DocumentFiles;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.document.WebAddress;
import com.financeengine.filings.internal.fetch.Download;
import com.financeengine.filings.internal.fetch.FetchException;
import com.financeengine.filings.internal.fetch.Fetcher;
import com.financeengine.filings.internal.fetch.SitePermit;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lists a site's documents, then downloads those not yet stored. Every request goes through the
 * {@link Fetcher}. Whatever the fetcher says ends the step for good: asking again is the owner's
 * decision. Retries are only for a killed process or our own database or disk.
 */
class CollectSiteWorkflow {

    static final String NAME = "filings.collect-site";

    private static final RetryPolicy RETRY = new RetryPolicy(3, Duration.ofMinutes(1), 3, Duration.ofMinutes(10));
    // Six requests, each of up to five minutes after a wait of up to one.
    private static final Duration STEP_TIMEOUT = Duration.ofMinutes(40);
    private static final long LARGEST_PAGE = 10 * 1024 * 1024;
    private static final int LONGEST_REASON = 1000;
    private static final String STOPPED = "The run was stopped";
    private static final String NO_LINKS = "No document links in the page. If it builds them with JavaScript,"
            + " add a direct document address or save the files by hand";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Fetcher fetcher;
    private final SiteStore sites;
    private final DocumentStore documents;
    private final DocumentFiles files;
    private final TransactionOperations transaction;
    private final Clock clock;
    // The fetcher's run counts its requests, so both steps share it. After a restart it starts anew.
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    CollectSiteWorkflow(Fetcher fetcher, SiteStore sites, DocumentStore documents, DocumentFiles files,
            TransactionOperations transaction, Clock clock) {
        this.fetcher = fetcher;
        this.sites = sites;
        this.documents = documents;
        this.files = files;
        this.transaction = transaction;
        this.clock = clock;
    }

    private record Input(UUID companyId) {
    }

    private record Listed(UUID companyId, int linksFound, int newLinks, int outsideApprovedHosts, String note) {
    }

    private record Downloaded(int stored, int failed, int waiting) {
    }

    private record Session(SitePermit permit, Set<String> hosts, Fetcher.Run run) {
    }

    WorkflowDefinition definition() {
        List<StepDefinition> steps = List.of(step("list", this::list), step("download", this::download));
        return new WorkflowDefinition(NAME, 1, steps, Optional.empty(), false);
    }

    static String input(UUID companyId) {
        return JSON.writeValueAsString(new Input(companyId));
    }

    private static StepDefinition step(String name, StepHandler handler) {
        return new StepDefinition(name, handler, RETRY, STEP_TIMEOUT);
    }

    private StepResult list(StepContext context) throws Exception {
        files.removeStale();
        UUID companyId = companyId(context);
        Session session = open(companyId);
        ListingLinks.Links links = links(companyId, session);
        sessions.put(context.runId(), session);
        Set<String> known = documents.documents(companyId, Integer.MAX_VALUE).stream()
                .map(DocumentRecord::url)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int newLinks = (int) links.fetchable().stream().filter(url -> !known.contains(url.toString())).count();
        String note = links.fetchable().isEmpty() ? NO_LINKS : null;
        Instant now = clock.instant();
        Runnable writes = () -> links.fetchable().forEach(url ->
                documents.addListed(companyId, url.toString(), WebAddress.fileName(url), now));
        Listed listed = new Listed(companyId, links.fetchable().size(), newLinks, links.elsewhere(), note);
        return new StepResult(JSON.writeValueAsString(listed), List.of(), writes);
    }

    private ListingLinks.Links links(UUID companyId, Session session) throws IOException, InterruptedException {
        Download page;
        try {
            page = session.run().listingPage();
        } catch (FetchException e) {
            throw ended(companyId, e, List.of());
        }
        try {
            if (page.bytes() > LARGEST_PAGE) {
                throw new PermanentStepException("The listing page is too large to be read");
            }
            return ListingLinks.read(page.file(), page.url(), session.hosts());
        } finally {
            Files.deleteIfExists(page.file());
        }
    }

    private StepResult download(StepContext context) throws Exception {
        UUID companyId = companyId(context);
        Session session = sessions.remove(context.runId());
        if (session == null) {
            session = open(companyId);
        }
        Set<String> hosts = session.hosts();
        List<DocumentRecord> pending = documents.pending(companyId).stream()
                .filter(document -> WebAddress.https(document.url())
                        .filter(url -> hosts.contains(WebAddress.host(url.getHost())))
                        .isPresent())
                .toList();
        List<Runnable> writes = new ArrayList<>();
        int stored = 0;
        int failed = 0;
        for (DocumentRecord document : pending) {
            // The owner or another run may have changed or blocked the entry meanwhile.
            requireUnchanged(companyId, session, writes);
            try {
                Download download = session.run().document(URI.create(document.url()));
                files.keep(download.file(), download.sha256());
                Instant now = clock.instant();
                writes.add(() -> documents.markStored(document.id(), download.sha256(), now));
                stored++;
            } catch (FetchException e) {
                if (e.kind() == FetchException.Kind.LIMIT_REACHED) {
                    break;
                }
                if (e.kind() == FetchException.Kind.REFUSED || e.getMessage().startsWith(STOPPED)) {
                    throw ended(companyId, e, writes);
                }
                // With such a cause no request was made: the host's robots.txt could not be read.
                if (!(e.getCause() instanceof FetchException)) {
                    Instant now = clock.instant();
                    String problem = reason(e);
                    writes.add(() -> documents.markTried(document.id(), now, problem));
                    failed++;
                }
            }
        }
        Downloaded result = new Downloaded(stored, failed, pending.size() - stored - failed);
        return new StepResult(JSON.writeValueAsString(result), List.of(), () -> writes.forEach(Runnable::run));
    }

    private Session open(UUID companyId) {
        Site site = sites.site(companyId)
                .orElseThrow(() -> new PermanentStepException("The company has no site entry"));
        SitePermit permit = SitePermits.of(site);
        try {
            return new Session(permit, SitePermits.hosts(site), fetcher.start(permit));
        } catch (FetchException e) {
            throw new PermanentStepException(e.getMessage(), e);
        }
    }

    private void requireUnchanged(UUID companyId, Session session, List<Runnable> writes) {
        if (!sites.site(companyId).map(SitePermits::of).equals(Optional.of(session.permit()))) {
            save(writes);
            throw new PermanentStepException("The site entry changed during the run; start another");
        }
    }

    /**
     * A step that throws has none of its writes applied, so what has to outlast the failure is
     * written here, in one transaction: the documents already stored and a refusal's block. Each
     * write is harmless if repeated.
     */
    private PermanentStepException ended(UUID companyId, FetchException failure, List<Runnable> writes) {
        List<Runnable> all = new ArrayList<>(writes);
        if (failure.kind() == FetchException.Kind.REFUSED) {
            all.add(() -> sites.block(companyId, reason(failure)));
        }
        save(all);
        return new PermanentStepException(failure.getMessage(), failure);
    }

    private void save(List<Runnable> writes) {
        transaction.executeWithoutResult(status -> writes.forEach(Runnable::run));
    }

    private static String reason(FetchException failure) {
        String message = failure.getMessage();
        return message.length() <= LONGEST_REASON ? message : message.substring(0, LONGEST_REASON);
    }

    private static UUID companyId(StepContext context) {
        return JSON.readValue(context.inputJson(), Input.class).companyId();
    }
}
