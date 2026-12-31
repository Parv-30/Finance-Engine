package com.financeengine.marketdata.internal.nav.fetch;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** The NAV files of the Association of Mutual Funds in India. */
public class AmfiNavSource implements NavSource {

    private static final DateTimeFormatter QUERY_DATE =
            DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH);
    private static final Duration ONLINE_CHECK_TIMEOUT = Duration.ofSeconds(5);

    private final AmfiSettings settings;
    private final Clock clock;
    private final NavFileStore files;
    private final Downloader downloader;
    private final ReadingProfiles profiles;

    /** Reads the built-in layouts only. The application passes its profiles; some tests have none. */
    public AmfiNavSource(AmfiSettings settings, Clock clock) {
        this(settings, clock, noProfiles());
    }

    public AmfiNavSource(AmfiSettings settings, Clock clock, ReadingProfiles profiles) {
        this.settings = settings;
        this.clock = clock;
        this.files = new NavFileStore(settings.cacheDir());
        this.downloader = new Downloader(settings.maxBytes(), settings.deadline());
        this.profiles = profiles;
    }

    @Override
    public NavFile fetchLatest() throws IOException, InterruptedException {
        return fetch(settings.latestUrl());
    }

    @Override
    public NavFile fetchHistory(LocalDate from, LocalDate to) throws IOException, InterruptedException {
        return fetch(historyOf(from, to));
    }

    @Override
    public NavFile fetchPastRange(LocalDate from, LocalDate to) throws IOException, InterruptedException {
        URI url = historyOf(from, to);
        return stored(url, downloader.downloadUnredirected(url, files::save));
    }

    private URI historyOf(LocalDate from, LocalDate to) {
        return URI.create(settings.historyUrl()
                + "?frmdt=" + QUERY_DATE.format(from) + "&todt=" + QUERY_DATE.format(to));
    }

    @Override
    public ParsedNavFile read(NavLayout layout, String path) throws IOException {
        Optional<ReadingProfile> profile = profileFor(layout, path);
        try (Reader text = text(path)) {
            return NavParser.parse(layout, profile.map(found -> found.convert(text)).orElse(text));
        }
    }

    // Looked up by the file's own header line, so a file of another layout is read as it always was.
    private Optional<ReadingProfile> profileFor(NavLayout layout, String path) throws IOException {
        try (BufferedReader lines = new BufferedReader(text(path))) {
            String first = lines.readLine();
            if (first == null) {
                return Optional.empty();
            }
            Optional<ReadingProfile> profile =
                    profiles.find(layout, first.startsWith("\uFEFF") ? first.substring(1) : first);
            return profile.isPresent() && profile.get().appliesTo(lines) ? profile : Optional.empty();
        }
    }

    // Malformed bytes are replaced, not refused: the encoding of the latest file is not confirmed.
    @Override
    public Reader text(String path) throws IOException {
        return new InputStreamReader(files.open(path), StandardCharsets.UTF_8);
    }

    private static ReadingProfiles noProfiles() {
        return new ReadingProfiles() {
            @Override
            public Optional<ReadingProfile> find(NavLayout layout, String headerLine) {
                return Optional.empty();
            }

            @Override
            public void add(ReadingProfile profile, UUID repairId) {
                throw new UnsupportedOperationException("This source keeps no profiles");
            }
        };
    }

    @Override
    public boolean isOnline() {
        return accepts(settings.latestUrl());
    }

    @Override
    public boolean isHistoryOnline() {
        return accepts(settings.historyUrl());
    }

    private static boolean accepts(URI url) {
        int port = url.getPort() != -1 ? url.getPort() : "https".equalsIgnoreCase(url.getScheme()) ? 443 : 80;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(url.getHost(), port), (int) ONLINE_CHECK_TIMEOUT.toMillis());
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private NavFile fetch(URI url) throws IOException, InterruptedException {
        return stored(url, downloader.download(url, files::save));
    }

    private NavFile stored(URI url, NavFileStore.Stored stored) {
        return new NavFile(stored.sha256(), url.toString(), stored.path(), stored.sizeBytes(), clock.instant());
    }
}
