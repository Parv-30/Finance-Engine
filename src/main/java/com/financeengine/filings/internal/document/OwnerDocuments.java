package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.InboxReport;
import com.financeengine.filings.api.InvalidDocumentException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

class OwnerDocuments implements Documents {

    private static final Pattern INBOX_NAME =
            Pattern.compile("([A-Z]{2}[A-Z0-9]{9}[0-9])[ _.-].*");
    private static final Pattern DOCUMENT_TYPE = Pattern.compile("(?i).*\\.(pdf|xml|xbrl|zip)");
    // The owner's dates are Indian ones.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private final Companies companies;
    private final DocumentStore store;
    private final DocumentFiles files;
    private final ApprovedHosts approvedHosts;
    private final Clock clock;

    OwnerDocuments(Companies companies, DocumentStore store, DocumentFiles files, ApprovedHosts approvedHosts,
            Clock clock) {
        this.companies = companies;
        this.store = store;
        this.files = files;
        this.approvedHosts = approvedHosts;
        this.clock = clock;
    }

    @Override
    public List<DocumentRecord> documents(UUID companyId, int limit) {
        require(limit > 0, "The limit must be above zero");
        requireCompany(companyId);
        return store.documents(companyId, limit);
    }

    @Override
    public DocumentRecord update(UUID id, DocumentUpdate update) {
        require(update != null && update.kind() != null, "A kind is required");
        require(update.publishedOn() == null
                        || !update.publishedOn().isAfter(LocalDate.ofInstant(clock.instant(), ZONE)),
                "The publication date is in the future");
        DocumentRecord document = document(id);
        String url = document.url();
        if (update.url() != null && !update.url().equals(url)) {
            if (document.status() != DocumentStatus.LISTED) {
                throw new DocumentConflictException("Only a document not yet stored can get another address");
            }
            url = approved(document.companyId(), update.url()).toString();
        }
        store.update(id, update.kind(), update.publishedOn(), url);
        return document(id);
    }

    @Override
    public DocumentRecord addAddress(UUID companyId, String url) {
        requireCompany(companyId);
        URI address = approved(companyId, url);
        store.addListed(companyId, address.toString(), WebAddress.fileName(address), clock.instant());
        return store.documents(companyId, Integer.MAX_VALUE).stream()
                .filter(document -> address.toString().equals(document.url()))
                .findFirst()
                .orElseThrow();
    }

    @Override
    public DocumentContent content(UUID id) {
        DocumentRecord document = document(id);
        if (document.status() != DocumentStatus.STORED) {
            throw new DocumentConflictException("The document is not stored yet");
        }
        return new DocumentContent(files.file(document.sha256()), document.originalName());
    }

    @Override
    public InboxReport scanInbox() {
        try {
            files.removeStale();
            Scan scan = new Scan(companiesByIsin());
            for (Path file : inboxFiles()) {
                scan.take(file);
            }
            return new InboxReport(scan.added, scan.alreadyStored, List.copyOf(scan.refused));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final class Scan {

        private final Map<String, UUID> byIsin;
        private final List<InboxReport.Refused> refused = new ArrayList<>();
        private int added;
        private int alreadyStored;

        private Scan(Map<String, UUID> byIsin) {
            this.byIsin = byIsin;
        }

        private void take(Path file) {
            String name = file.getFileName().toString();
            try {
                require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS), "Not an ordinary file");
                Matcher isin = INBOX_NAME.matcher(name);
                require(isin.matches(), "The name does not start with an ISIN");
                UUID company = byIsin.get(isin.group(1));
                require(company != null, "No company has this ISIN");
                require(DOCUMENT_TYPE.matcher(name).matches(), "Not a pdf, xml, xbrl or zip file");
                String sha256 = files.copy(file);
                if (store.addFromInbox(company, sha256, WebAddress.displayName(name), clock.instant())) {
                    added++;
                } else {
                    alreadyStored++;
                }
            } catch (InvalidDocumentException e) {
                refused.add(new InboxReport.Refused(name, e.getMessage()));
            } catch (IOException e) {
                refused.add(new InboxReport.Refused(name, "Could not be read or stored"));
            }
        }
    }

    private List<Path> inboxFiles() throws IOException {
        Path inbox = files.inbox();
        if (!Files.isDirectory(inbox)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(inbox)) {
            return entries.sorted(Comparator.comparing((Path file) -> file.getFileName().toString())).toList();
        }
    }

    private Map<String, UUID> companiesByIsin() {
        Map<String, UUID> byIsin = new HashMap<>();
        for (Company company : companies.all()) {
            company.isins().forEach(isin -> byIsin.put(isin, company.id()));
        }
        return byIsin;
    }

    private URI approved(UUID companyId, String url) {
        URI address = WebAddress.https(url)
                .orElseThrow(() -> new InvalidDocumentException("Not an HTTPS address"));
        require(approvedHosts.of(companyId).contains(WebAddress.host(address.getHost())),
                "The host is not one of the company's site entry");
        return address;
    }

    private DocumentRecord document(UUID id) {
        return store.document(id).orElseThrow(() -> new DocumentNotFoundException(id));
    }

    private void requireCompany(UUID companyId) {
        if (companies.company(companyId).isEmpty()) {
            throw new CompanyNotFoundException(companyId);
        }
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidDocumentException(reason);
        }
    }
}
