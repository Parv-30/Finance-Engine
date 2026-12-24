package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Reads;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reading statements from PDFs, and what the owner checks a reading against. */
@RestController
@RequestMapping("/api/v1")
class ReadController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final Reads reads;

    ReadController(Reads reads) {
        this.reads = reads;
    }

    @PostMapping("/documents/{id}/reads")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedReadResponse start(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        FilingsRequest.Read read = FilingsRequest.read(body);
        return StartedReadResponse.of(reads.start(id, read.periodEnd(), read.basis(), read.pages()));
    }

    @GetMapping("/filings/reads")
    List<ReadResponse> reads(@RequestParam(defaultValue = "50") int limit) {
        return reads.reads(Limits.check(limit)).stream().map(ReadResponse::of).toList();
    }

    @GetMapping("/filings/reads/{id}")
    ReadDetailResponse read(@PathVariable UUID id) {
        return ReadDetailResponse.of(reads.read(id));
    }

    @GetMapping("/filings/reads/{id}/sheet")
    ResponseEntity<byte[]> sheet(@PathVariable UUID id) {
        byte[] sheet = reads.sheet(id).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("reading-" + id + ".csv")
                        .build()
                        .toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(sheet);
    }

    // Our own picture of the page: the file itself is never shown by the browser.
    @GetMapping("/documents/{id}/pages/{page}/image")
    ResponseEntity<byte[]> pageImage(@PathVariable UUID id, @PathVariable int page) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header("X-Content-Type-Options", "nosniff")
                .body(reads.pageImage(id, page));
    }
}
