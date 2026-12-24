package com.financeengine.filings.internal.fetch;

import static com.financeengine.filings.internal.fetch.FetchException.Kind.DISALLOWED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.FAILED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.LIMIT_REACHED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.NOT_PERMITTED;
import static com.financeengine.filings.internal.fetch.FetchException.Kind.REFUSED;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.SSLSocketFactory;

/**
 * Every request to a company's website passes through here (RFC 0005). One request is made at a
 * time, however many runs there are.
 */
public final class Fetcher {

    private static final String AGENT = "finance-engine";
    private static final Duration DEADLINE = Duration.ofMinutes(5);
    private static final Duration LONGEST_CRAWL_DELAY = Duration.ofSeconds(60);
    private static final int LARGEST_ROBOTS = 512 * 1024;
    private static final int SNIFFED = 1024;
    private static final Set<Integer> REFUSALS = Set.of(401, 403, 429, 503);
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    interface Sleeper {
        void sleep(Duration time) throws InterruptedException;
    }

    /** The URL to ask for and the address to connect to. */
    record Target(URI url, InetAddress address) {
    }

    /**
     * What tests replace.
     *
     * @param route where a request that passed the rules really goes
     */
    record Network(Resolver resolver, BiFunction<URI, InetAddress, Target> route, Sleeper sleeper,
            Duration deadline) {
    }

    /** A redirect, or what was made of the answer. */
    private record Answer<T>(URI redirect, T value) {
    }

    private interface BodyReader<T> {
        T read(int status, HttpHeaders headers, InputStream body) throws IOException;
    }

    private interface DiskStep<T> {
        T run() throws IOException;
    }

    private final FilingsProperties properties;
    private final Clock clock;
    private final Network network;
    private final Transport transport;
    private final ReentrantLock oneAtATime = new ReentrantLock();
    private final Map<String, Duration> crawlDelays = new HashMap<>();
    // Set at start, since the time of the last request before a restart is not known.
    private Instant lastRequestEnded;

    Fetcher(FilingsProperties properties, Clock clock) {
        this(properties, clock, new Network(InetAddress::getAllByName, Target::new, Thread::sleep, DEADLINE));
    }

    Fetcher(FilingsProperties properties, Clock clock, Network network) {
        this.properties = properties;
        this.clock = clock;
        this.network = network;
        this.transport = new Transport(properties.userAgent(), network.deadline(),
                (SSLSocketFactory) SSLSocketFactory.getDefault());
        this.lastRequestEnded = clock.instant();
    }

    /** Begins a run on one site. No request is made yet. */
    public Run start(SitePermit permit) throws FetchException {
        if (!properties.scrapeEnabled()) {
            throw new FetchException(NOT_PERMITTED, "Scraping is switched off (finance.filings.scrape-enabled)");
        }
        boolean verdictPermits = permit.verdict() == SitePermit.Verdict.ALLOWED
                || permit.verdict() == SitePermit.Verdict.UNCLEAR && permit.riskAcceptedOn() != null;
        if (!verdictPermits || permit.state() != SitePermit.State.ACTIVE) {
            throw new FetchException(NOT_PERMITTED, "The site entry does not permit fetching: verdict "
                    + permit.verdict() + ", state " + permit.state());
        }
        URI listing = permit.listingUrl();
        Set<String> hosts = Stream.concat(Stream.ofNullable(listing.getHost()), permit.documentHosts().stream())
                .map(AddressRules::host)
                .collect(Collectors.toUnmodifiableSet());
        AddressRules.check(listing, hosts);
        return new Run(listing, hosts);
    }

    /** One run on one site: its robots rules, its count of requests and whether it has been stopped. */
    public final class Run {

        private final URI listing;
        private final Set<String> hosts;
        private final Map<String, RobotsRules> robots = new HashMap<>();
        private final Map<String, FetchException> unreadableRobots = new HashMap<>();
        private int requests;
        private FetchException stopped;

        private Run(URI listing, Set<String> hosts) {
            this.listing = listing;
            this.hosts = hosts;
        }

        public Download listingPage() throws FetchException, InterruptedException {
            return fetch(listing, false);
        }

        /** As the listing page, but a web page in its place is a refusal. */
        public Download document(URI url) throws FetchException, InterruptedException {
            return fetch(url, true);
        }

        private Download fetch(URI url, boolean document) throws FetchException, InterruptedException {
            oneAtATime.lockInterruptibly();
            try {
                if (stopped != null) {
                    throw new FetchException(stopped.kind(), "The run was stopped: " + stopped.getMessage(), stopped);
                }
                URI current = url;
                while (true) {
                    URI asked = current;
                    AddressRules.check(asked, hosts);
                    if (!robotsFor(asked).allows(pathOf(asked))) {
                        throw new FetchException(DISALLOWED, "robots.txt does not allow " + asked);
                    }
                    Answer<Download> answer = send(asked, (status, headers, body) -> {
                        if (REDIRECTS.contains(status)) {
                            return new Answer<>(target(asked, headers), null);
                        }
                        requireOk(asked, status);
                        return new Answer<>(null, save(asked, headers, body, document));
                    });
                    if (answer.redirect() == null) {
                        return answer.value();
                    }
                    current = answer.redirect();
                }
            } finally {
                oneAtATime.unlock();
            }
        }

        private RobotsRules robotsFor(URI url) throws FetchException, InterruptedException {
            String origin = origin(url);
            FetchException before = unreadableRobots.get(origin);
            if (before != null) {
                throw new FetchException(before.kind(), before.getMessage(), before);
            }
            RobotsRules rules = robots.get(origin);
            if (rules == null) {
                try {
                    rules = readRobots(URI.create("https://" + url.getRawAuthority() + "/robots.txt"));
                } catch (FetchException e) {
                    unreadableRobots.put(origin, e);
                    throw e;
                }
                robots.put(origin, rules);
                // Capped, so that a later run does not sleep for a delay that only stops this one.
                Duration delay = rules.crawlDelay();
                crawlDelays.put(origin, delay.compareTo(LONGEST_CRAWL_DELAY) > 0 ? LONGEST_CRAWL_DELAY : delay);
            }
            if (rules.crawlDelay().compareTo(LONGEST_CRAWL_DELAY) > 0) {
                throw stop(new FetchException(NOT_PERMITTED, "robots.txt of " + origin
                        + " asks for more than 60 seconds between requests"));
            }
            return rules;
        }

        private RobotsRules readRobots(URI url) throws FetchException, InterruptedException {
            URI current = url;
            while (true) {
                URI asked = current;
                AddressRules.check(asked, hosts);
                Answer<RobotsRules> answer = send(asked, (status, headers, body) -> {
                    if (status == 404) {
                        return new Answer<>(null, RobotsRules.NONE);
                    }
                    if (REDIRECTS.contains(status)) {
                        return new Answer<>(target(asked, headers), null);
                    }
                    requireOk(asked, status);
                    return new Answer<>(null, parseRobots(asked, headers, body));
                });
                if (answer.redirect() == null) {
                    return answer.value();
                }
                current = answer.redirect();
            }
        }

        private RobotsRules parseRobots(URI url, HttpHeaders headers, InputStream body) throws IOException {
            PushbackInputStream start = new PushbackInputStream(body, 2);
            byte[] magic = start.readNBytes(2);
            start.unread(magic);
            // Some servers compress without saying so, which would read as no rules at all.
            boolean compressed = magic.length == 2 && magic[0] == 0x1f && magic[1] == (byte) 0x8b;
            InputStream decoded = compressed && headers.firstValue("Content-Encoding").isEmpty()
                    ? new GZIPInputStream(start)
                    : decoded(url, headers, start);
            byte[] content = decoded.readNBytes(LARGEST_ROBOTS + 1);
            if (content.length > LARGEST_ROBOTS) {
                throw new FetchException(FAILED, "Too large to be read whole: " + url);
            }
            String text = new String(content, StandardCharsets.UTF_8);
            boolean page = text.replace("\uFEFF", "").stripLeading().startsWith("<")
                    || isHtml(headers) && !text.toLowerCase(Locale.ROOT).contains("user-agent");
            if (page) {
                throw stop(new FetchException(REFUSED, "A web page came in place of " + url));
            }
            return RobotsRules.parse(text, AGENT);
        }

        /** The one place a request is made. */
        private <T> T send(URI url, BodyReader<T> reader) throws FetchException, InterruptedException {
            if (requests >= properties.maxRequestsPerRun()) {
                throw new FetchException(LIMIT_REACHED, "The run has made its " + requests + " requests");
            }
            waitBefore(url);
            InetAddress address = publicAddressOf(url);
            requests++;
            try {
                Target target = network.route().apply(url, address);
                return transport.get(target.url(), target.address(), reader::read);
            } catch (FetchException e) {
                throw e;
            } catch (IOException e) {
                throw new FetchException(FAILED, "Could not fetch " + url + ": " + e.getMessage(), e);
            } finally {
                lastRequestEnded = clock.instant();
            }
        }

        private void requireOk(URI url, int status) throws FetchException {
            if (REFUSALS.contains(status)) {
                throw stop(new FetchException(REFUSED, "Refused with status " + status + ": " + url));
            }
            if (status != 200) {
                throw new FetchException(FAILED, "Answered status " + status + ": " + url);
            }
        }

        private Download save(URI url, HttpHeaders headers, InputStream body, boolean document) throws IOException {
            PushbackInputStream content = new PushbackInputStream(decoded(url, headers, body), SNIFFED);
            // By its type first, so that a page is known even if its body cannot be read.
            if (document && (isHtml(headers) || looksLikeAPage(start(content)))) {
                throw stop(new FetchException(REFUSED, "A web page came in place of the document " + url));
            }
            Path file = onDisk(url, () -> {
                Files.createDirectories(properties.dataDir());
                return Files.createTempFile(properties.dataDir(), "download-", ".part");
            });
            boolean complete = false;
            try {
                MessageDigest digest = sha256();
                long bytes = copy(url, content, file, digest);
                complete = true;
                return new Download(url, file, HexFormat.of().formatHex(digest.digest()), bytes,
                        headers.firstValue("Content-Type").orElse(null));
            } finally {
                if (!complete) {
                    onDisk(url, () -> Files.deleteIfExists(file));
                }
            }
        }

        /** The first bytes, left in the stream. */
        private byte[] start(PushbackInputStream content) throws IOException {
            byte[] start = content.readNBytes(SNIFFED);
            content.unread(start);
            return start;
        }

        private long copy(URI url, InputStream content, Path file, MessageDigest digest) throws IOException {
            long bytes = 0;
            byte[] buffer = new byte[64 * 1024];
            try (OutputStream out = onDisk(url, () -> Files.newOutputStream(file))) {
                for (int read = content.read(buffer); read >= 0; read = content.read(buffer)) {
                    bytes += read;
                    if (bytes > properties.maxBytes().toBytes()) {
                        throw new FetchException(FAILED, "Larger than " + properties.maxBytes() + ": " + url);
                    }
                    digest.update(buffer, 0, read);
                    int length = read;
                    onDisk(url, () -> {
                        out.write(buffer, 0, length);
                        return null;
                    });
                }
                // Closed here, so that a failure to finish the file is also told apart from the network's.
                onDisk(url, () -> {
                    out.close();
                    return null;
                });
            }
            return bytes;
        }

        /**
         * A failure of this computer's disk gets a fixed reason and no cause: the reason is stored
         * and shown, and the cause's message can hold a local path.
         */
        private <T> T onDisk(URI url, DiskStep<T> step) throws FetchException {
            try {
                return step.run();
            } catch (IOException e) {
                throw new FetchException(FAILED, "Could not save the download on this computer: " + url);
            }
        }

        private FetchException stop(FetchException reason) {
            stopped = reason;
            return reason;
        }
    }

    private void waitBefore(URI url) throws InterruptedException {
        Duration delay = crawlDelays.getOrDefault(origin(url), Duration.ZERO);
        Duration gap = delay.compareTo(properties.requestGap()) > 0 ? delay : properties.requestGap();
        Duration wait = Duration.between(clock.instant(), lastRequestEnded.plus(gap));
        if (wait.isPositive()) {
            network.sleeper().sleep(wait);
        }
    }

    /** The address to connect to. All of the host's addresses have to be public. */
    private InetAddress publicAddressOf(URI url) throws FetchException {
        InetAddress[] addresses;
        try {
            addresses = network.resolver().resolve(url.getHost());
        } catch (UnknownHostException e) {
            throw new FetchException(FAILED, "Unknown host: " + url.getHost(), e);
        }
        if (addresses.length == 0 || !Stream.of(addresses).allMatch(AddressRules::isPublic)) {
            throw new FetchException(NOT_PERMITTED,
                    "Not requested, the host is on this computer or a private network: " + url);
        }
        return addresses[0];
    }

    private static String origin(URI url) {
        return AddressRules.host(url.getHost()) + ":" + (url.getPort() < 0 ? 443 : url.getPort());
    }

    private static String pathOf(URI url) {
        String path = url.getRawPath().isEmpty() ? "/" : url.getRawPath();
        return url.getRawQuery() == null ? path : path + "?" + url.getRawQuery();
    }

    private static URI target(URI from, HttpHeaders headers) throws FetchException {
        String location = headers.firstValue("Location")
                .orElseThrow(() -> new FetchException(FAILED, "A redirect to nowhere: " + from))
                .strip();
        try {
            return from.resolve(URI.create(location));
        } catch (IllegalArgumentException e) {
            throw new FetchException(FAILED, "A redirect to an unreadable address: " + from, e);
        }
    }

    /** Some servers compress although no compression was asked for. */
    private static InputStream decoded(URI url, HttpHeaders headers, InputStream body) throws IOException {
        String encoding = headers.firstValue("Content-Encoding").orElse("identity").strip().toLowerCase(Locale.ROOT);
        return switch (encoding) {
            case "identity" -> body;
            case "gzip", "x-gzip" -> new GZIPInputStream(body);
            default -> throw new FetchException(FAILED, "Unreadable encoding " + encoding + ": " + url);
        };
    }

    private static boolean isHtml(HttpHeaders headers) {
        return headers.firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).contains("html");
    }

    private static boolean looksLikeAPage(byte[] start) {
        String text = new String(start, StandardCharsets.ISO_8859_1)
                // A byte order mark, as these single bytes.
                .replace("\u00ef\u00bb\u00bf", "")
                .stripLeading()
                .toLowerCase(Locale.ROOT);
        return text.startsWith("<") && (text.contains("<html") || text.contains("<!doctype html"))
                || Stream.of("<head", "<body", "<script").anyMatch(text::startsWith);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
