package com.example.notes;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Routes and validation. No Catalyst calls here. */
@RestController
class NoteController {

    private static final int MAX_TEXT = 5000;
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{0,49}");

    record NewNote(String slug, String text) {
    }

    record Page(List<Note> notes, boolean more) {
    }

    @GetMapping("/")
    Map<String, String> home() {
        return Map.of("app", "catalyst-spring-boot-starter", "health", "/health", "notes", "/notes");
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @PostMapping("/notes")
    @ResponseStatus(HttpStatus.CREATED)
    Note create(@RequestBody NewNote body, HttpServletRequest request) {
        String slug = readSlug(body.slug());
        String text = body.text() == null ? "" : body.text().strip();
        if (text.isEmpty() || text.length() > MAX_TEXT) {
            throw new BadInput("text must have 1 to " + MAX_TEXT + " characters");
        }
        try (NoteStore store = NoteStore.forRequest(request)) {
            return store.add(slug, text);
        }
    }

    @GetMapping("/notes")
    Page list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            HttpServletRequest request) {
        if (limit < 1 || limit > 100 || offset < 0 || offset > 10_000) {
            throw new BadInput("limit must be 1 to 100 and offset 0 to 10000");
        }
        try (NoteStore store = NoteStore.forRequest(request)) {
            // One row more than asked for shows whether there is another page.
            List<Note> notes = store.newest(limit + 1, offset);
            boolean more = notes.size() > limit;
            return new Page(more ? notes.subList(0, limit) : notes, more);
        }
    }

    @GetMapping("/notes/{slug}")
    Note get(@PathVariable String slug, HttpServletRequest request) {
        String wanted = readSlug(slug);
        try (NoteStore store = NoteStore.forRequest(request)) {
            return store.get(wanted).orElseThrow(NotFound::new);
        }
    }

    private static String readSlug(String value) {
        // Lower case, because ZCQL `=` ignores case and a unique column does not.
        String slug = value == null ? "" : value.toLowerCase(Locale.ROOT);
        if (!SLUG.matcher(slug).matches()) {
            throw new BadInput("slug must have 1 to 50 letters, digits or hyphens");
        }
        return slug;
    }

    static class BadInput extends RuntimeException {
        BadInput(String message) {
            super(message);
        }
    }

    static class NotFound extends RuntimeException {
    }
}
