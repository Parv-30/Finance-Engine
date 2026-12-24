package com.financeengine.filings.internal.notes;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.InvalidNotesException;
import com.financeengine.filings.api.NotesRefusedException;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.pdf.PdfDocument;
import com.financeengine.filings.internal.pdf.PdfLimits;
import com.financeengine.filings.internal.pdf.PdfRefusedException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The one place that decides what of a document may be sent, and builds that text. */
class ReportPages {

    static final String PROMPT_VERSION = "1";
    static final int MOST_PAGES = 20;
    // Leaves room for the instructions within the model client's default limit of 60,000.
    static final int MOST_CHARACTERS = 58_000;
    // Where a report says whose it is; a picked page's footer may not.
    private static final int FRONT_PAGES = 5;

    private final DocumentStore documentStore;
    private final Documents documents;
    private final Companies companies;
    private final Clock clock;

    ReportPages(DocumentStore documentStore, Documents documents, Companies companies, Clock clock) {
        this.documentStore = documentStore;
        this.documents = documents;
        this.companies = companies;
        this.clock = clock;
    }

    /** @param byPage each page's text, in page order */
    record Picked(UUID companyId, Map<Integer, String> byPage, String text, String hash) {

        List<Integer> pages() {
            return List.copyOf(byPage.keySet());
        }
    }

    Picked of(UUID documentId, List<Integer> pages) {
        List<Integer> numbers = checked(pages);
        DocumentRecord document = documentStore.document(documentId)
                .orElseThrow(() -> new DocumentNotFoundException(documentId));
        require(document.status() == DocumentStatus.STORED, "The file is not stored yet");
        require(document.kind() == DocumentKind.ANNUAL_REPORT
                || document.kind() == DocumentKind.FINANCIAL_RESULTS,
                "Only a document marked as an annual report or financial results is sent");
        Company company = companies.company(document.companyId()).orElseThrow();
        Map<Integer, String> byPage = read(documentId, numbers, company);
        StringBuilder text = new StringBuilder();
        byPage.forEach((page, content) ->
                text.append("=== page ").append(page).append(" ===\n").append(content).append('\n'));
        require(text.length() <= MOST_CHARACTERS, "The text is too long to send: pick fewer pages");
        return new Picked(company.id(), byPage, text.toString(),
                // the character zero is in neither, so no text can move from one to the other
                hash(documentId + "\n" + PROMPT_VERSION + "\n" + NotesWorkflow.INSTRUCTIONS + '\0' + text));
    }

    private Map<Integer, String> read(UUID documentId, List<Integer> numbers, Company company) {
        try (PdfDocument pdf = PdfDocument.open(documents.content(documentId).file(), PdfLimits.DEFAULTS,
                clock)) {
            if (numbers.getLast() > pdf.pageCount()) {
                throw new InvalidNotesException("The file has no page " + numbers.getLast());
            }
            Map<Integer, String> byPage = new LinkedHashMap<>();
            for (int page : numbers) {
                String text = text(pdf, page);
                require(!text.isBlank(), "Page " + page + " has no text");
                byPage.put(page, text);
            }
            Stream<String> front = IntStream.rangeClosed(1, Math.min(FRONT_PAGES, pdf.pageCount()))
                    .mapToObj(page -> text(pdf, page));
            require(Stream.concat(byPage.values().stream(), front).anyMatch(text -> names(text, company)),
                    "Neither the first pages nor the picked ones name the company or its ISIN");
            return byPage;
        } catch (PdfRefusedException refused) {
            throw new NotesRefusedException("The PDF was refused: "
                    + refused.reason().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
    }

    private static String text(PdfDocument pdf, int page) {
        return String.join("\n", pdf.lines(page)).replace("\u0000", "");
    }

    private static boolean names(String text, Company company) {
        String words = words(text);
        String name = words(company.name()).replaceFirst(" (limited|ltd) $", " ");
        return !name.isBlank() && words.contains(name)
                || company.isins().stream().anyMatch(isin -> words.contains(words(isin)));
    }

    /** Lower case words between single spaces, with one at each end, so that only whole ones match. */
    private static String words(String text) {
        return " " + text.toLowerCase(Locale.ROOT).replace("&", " and ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").strip() + " ";
    }

    private static List<Integer> checked(List<Integer> pages) {
        if (pages == null || pages.isEmpty() || pages.stream().anyMatch(Objects::isNull)) {
            throw new InvalidNotesException("Pick the pages");
        }
        List<Integer> numbers = pages.stream().distinct().sorted().toList();
        if (numbers.getFirst() < 1 || numbers.size() > MOST_PAGES) {
            throw new InvalidNotesException("Pick at most " + MOST_PAGES + " pages, numbered from 1");
        }
        return numbers;
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new NotesRefusedException(reason);
        }
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
