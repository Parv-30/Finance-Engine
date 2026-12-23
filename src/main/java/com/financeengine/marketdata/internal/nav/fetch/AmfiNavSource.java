package com.financeengine.marketdata.internal.nav.fetch;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.IOException;
import java.io.InputStream;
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

/** The NAV files of the Association of Mutual Funds in India. */
public class AmfiNavSource implements NavSource {

    private static final DateTimeFormatter QUERY_DATE =
            DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH);
    private static final Duration ONLINE_CHECK_TIMEOUT = Duration.ofSeconds(5);

    private final AmfiSettings settings;
    private final Clock clock;
    private final NavFileStore files;
    private final Downloader downloader;

    public AmfiNavSource(AmfiSettings settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
        this.files = new NavFileStore(settings.cacheDir());
        this.downloader = new Downloader(settings.maxBytes(), settings.deadline());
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
        // Malformed bytes are replaced, not refused: the encoding of the latest file is not confirmed.
        try (InputStream content = files.open(path);
                Reader text = new InputStreamReader(content, StandardCharsets.UTF_8)) {
            return NavParser.parse(layout, text);
        }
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
