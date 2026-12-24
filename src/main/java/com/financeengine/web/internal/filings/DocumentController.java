package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.Documents;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The documents, and the scan of the files the owner has put in the inbox. */
@RestController
@RequestMapping("/api/v1")
class DocumentController {

    private final Documents documents;

    DocumentController(Documents documents) {
        this.documents = documents;
    }

    @GetMapping("/companies/{id}/documents")
    List<DocumentResponse> documents(@PathVariable UUID id, @RequestParam(defaultValue = "50") int limit) {
        return documents.documents(id, Limits.check(limit)).stream().map(DocumentResponse::of).toList();
    }

    @PutMapping("/documents/{id}")
    DocumentResponse update(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        return DocumentResponse.of(documents.update(id, FilingsRequest.document(body)));
    }

    // The file is untrusted: it is only ever saved, never shown or run by the browser.
    @GetMapping("/documents/{id}/content")
    ResponseEntity<Resource> content(@PathVariable UUID id) {
        DocumentContent content = documents.content(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(content.name(), StandardCharsets.UTF_8)
                        .build()
                        .toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(content.file()));
    }

    @PostMapping("/filings/inbox-scan")
    InboxScanResponse scanInbox() {
        return InboxScanResponse.of(documents.scanInbox());
    }
}
