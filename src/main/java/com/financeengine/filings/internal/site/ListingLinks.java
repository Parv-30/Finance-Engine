package com.financeengine.filings.internal.site;

import com.financeengine.filings.internal.document.WebAddress;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** The links to documents on a listing page, which is untrusted. */
final class ListingLinks {

    private static final int MOST = 1000;
    private static final Pattern DOCUMENT_PATH = Pattern.compile("(?i).*\\.(pdf|xml|xbrl|zip)");

    /**
     * @param fetchable on an approved host, over HTTPS; in page order, each once
     * @param elsewhere document links that may not be fetched
     */
    record Links(List<URI> fetchable, int elsewhere) {
    }

    private ListingLinks() {
    }

    static Links read(Path page, URI address, Set<String> hosts) throws IOException {
        Set<URI> fetchable = new LinkedHashSet<>();
        List<URI> elsewhere = new ArrayList<>();
        for (Element link : Jsoup.parse(page.toFile(), null, address.toString()).select("a[href]")) {
            URI url = WebAddress.parse(link.absUrl("href")).orElse(null);
            if (url == null || url.getPath() == null || !DOCUMENT_PATH.matcher(url.getPath()).matches()) {
                continue;
            }
            if (WebAddress.https(url.toString()).isPresent() && hosts.contains(WebAddress.host(url.getHost()))) {
                if (fetchable.size() < MOST) {
                    fetchable.add(url);
                }
            } else {
                elsewhere.add(url);
            }
        }
        return new Links(List.copyOf(fetchable), elsewhere.size());
    }
}
