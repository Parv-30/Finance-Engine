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
import com.financeengine.filings.internal.pdf.FileLines;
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
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The one place that decides what of a document may be sent, and builds that text. */
class ReportPages {

    static final String PROMPT_VERSION = "2";
    static final int MOST_PAGES = 20;
    // Leaves room for the instructions within the model client's default limit of 60,000.
    static final int MOST_CHARACTERS = 58_000;
    // Where a report says whose it is; a picked page's footer may not.
    private static final int FRONT_PAGES = 5;

    private static final Pattern CLOSERS = Pattern.compile("[\"\u201d\u2019')\\]]+$");
    // a control character that is no white space, alone at the start of a line
    private static final Pattern BULLET = Pattern.compile("(?m)^([ \t]*+)[\\p{Cc}&&[^\\s]](?![\\p{Cc}&&[^\\s]])");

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

    /** @param byPage each page as sent, in page order */
    record Picked(UUID companyId, Map<Integer, NoteCheck.Page> byPage, String text, String hash) {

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
        Map<Integer, NoteCheck.Page> byPage = read(documentId, numbers, company);
        StringBuilder text = new StringBuilder();
        byPage.forEach((page, content) ->
                text.append("=== page ").append(page).append(" ===\n").append(content.text()).append('\n'));
        require(text.length() <= MOST_CHARACTERS, "The text is too long to send: pick fewer pages");
        return new Picked(company.id(), byPage, text.toString(),
                // the character zero is in neither, so no text can move from one to the other
                hash(documentId + "\n" + PROMPT_VERSION + "\n" + NotesWorkflow.INSTRUCTIONS + '\0' + text));
    }

    private Map<Integer, NoteCheck.Page> read(UUID documentId, List<Integer> numbers, Company company) {
        try (PdfDocument pdf = PdfDocument.open(documents.content(documentId).file(), PdfLimits.DEFAULTS,
                clock)) {
            if (numbers.getLast() > pdf.pageCount()) {
                throw new InvalidNotesException("The file has no page " + numbers.getLast());
            }
            Map<Integer, NoteCheck.Page> byPage = new LinkedHashMap<>();
            for (int page : numbers) {
                NoteCheck.Page sent = page(pdf, page);
                require(!sent.text().isBlank(), "Page " + page + " has no text");
                byPage.put(page, sent);
            }
            Stream<String> front = IntStream.rangeClosed(1, Math.min(FRONT_PAGES, pdf.pageCount()))
                    .mapToObj(page -> page(pdf, page).text());
            require(Stream.concat(byPage.values().stream().map(NoteCheck.Page::text), front).anyMatch(text -> names(text, company)),
                    "Neither the first pages nor the picked ones name the company or its ISIN");
            return byPage;
        } catch (PdfRefusedException refused) {
            throw new NotesRefusedException("The PDF was refused: "
                    + refused.reason().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
    }

    // In the order the file draws them: arranging by position mixes columns that stand side by side,
    // and then no sentence of either can be quoted.
    private static NoteCheck.Page page(PdfDocument pdf, int page) {
        FileLines file = pdf.linesWithHeadings(page);
        String shown = pdf.hasColumns(page) ? null : plain(String.join("\n", pdf.lines(page)));
        return new NoteCheck.Page(sentences(plain(String.join("\n", file.lines()))), headingEnds(file), shown);
    }

    /** Only the headings that follow a finished sentence. */
    private static Set<Integer> headingEnds(FileLines file) {
        return file.headings().stream()
                .filter(heading -> heading.first() > 0 && finished(file.lines().get(heading.first() - 1)))
                .map(heading -> NoteCheck.squashed(
                        plain(String.join("\n", file.lines().subList(0, heading.last() + 1)))).length())
                .collect(Collectors.toSet());
    }

    private static boolean finished(String line) {
        String bare = CLOSERS.matcher(line.strip()).replaceFirst("");
        return bare.matches(".*[.!?]") && !NoteCheck.ENDS_ABBREVIATED.matcher(bare).find();
    }

    /**
     * What a reply can copy as it stands: a model drops the mark a font leaves for a bullet and
     * straightens curly apostrophes. Any other control character stays, so that no quote runs across
     * it. Quotes are checked against exactly this text.
     */
    static String plain(String text) {
        String bulletless = BULLET.matcher(text).replaceAll("$1 ");
        // the database and the model take no NUL; another control character keeps its place
        return bulletless.replace('\u0000', '\u0001').replaceAll("[\u2018\u2019]", "'");
    }

    /**
     * The printed lines wrap anywhere, and a model quotes what starts and ends a line. Only the white
     * space changes, which the quote check does not tell apart.
     */
    static String sentences(String page) {
        StringBuilder text = new StringBuilder();
        String line = "";
        for (String word : page.strip().split("\\s+")) {
            text.append(line.isEmpty() ? "" : endsASentence(line) ? "\n" : " ").append(word);
            line = word;
        }
        return text.toString();
    }

    private static boolean endsASentence(String word) {
        String bare = CLOSERS.matcher(word).replaceFirst("");
        return bare.matches(".*[.!?;:]") && !NoteCheck.ENDS_ABBREVIATED.matcher(bare).find();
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
