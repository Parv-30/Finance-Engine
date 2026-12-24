package com.financeengine.web.internal.analysis;

import com.financeengine.filings.api.NotesPreview;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class NotesController {

    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    private final ReportNotes notes;

    NotesController(ReportNotes notes) {
        this.notes = notes;
    }

    private record Confirmation(List<Integer> pages, String contentHash) {
    }

    // The records of filings hold only what is to be shown, so they are sent as they are.
    @GetMapping("/documents/{id}/notes/preview")
    NotesPreview preview(@PathVariable UUID id, @RequestParam List<Integer> pages) {
        return notes.preview(id, pages);
    }

    /** Sends nothing but what the preview showed: its hash is the owner's confirmation. */
    @PostMapping("/documents/{id}/notes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedNotesResponse start(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        Confirmation confirmed = confirmation(body);
        return new StartedNotesResponse(notes.start(id, confirmed.pages(), confirmed.contentHash()));
    }

    @GetMapping("/companies/{id}/notes")
    List<ReportNote> notes(@PathVariable UUID id) {
        return notes.notes(id);
    }

    // Read as a map, so that another field or type is refused, not dropped or converted.
    private static Confirmation confirmation(Map<String, Object> body) {
        if (body.keySet().equals(Set.of("pages", "contentHash"))
                && body.get("contentHash") instanceof String hash && HASH.matcher(hash).matches()
                && body.get("pages") instanceof List<?> pages
                && pages.stream().allMatch(Integer.class::isInstance)) {
            return new Confirmation(pages.stream().map(Integer.class::cast).toList(), hash);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Send only pages and contentHash, as the preview gave them");
    }
}
