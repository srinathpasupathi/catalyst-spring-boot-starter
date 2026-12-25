package com.example.notes;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns exceptions into status codes. Spring Boot handles all others. */
@RestControllerAdvice
class ErrorAnswers {

    @ExceptionHandler
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String, String> badInput(NoteController.BadInput error) {
        return error(error.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Map<String, String>> badBody(HttpMessageNotReadableException error) {
        // The JSON reader wraps the exception that RequestGuard throws while it reads.
        if (error.getMostSpecificCause() instanceof RequestGuard.BodyTooLarge) {
            return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(tooLarge());
        }
        return ResponseEntity.badRequest().body(error("Send a JSON object with slug and text"));
    }

    /** Not wrapped when the limit is passed after the end of the JSON, for example by spaces. */
    @ExceptionHandler(RequestGuard.BodyTooLarge.class)
    @ResponseStatus(HttpStatus.CONTENT_TOO_LARGE)
    Map<String, String> tooLarge() {
        return error("Body is too large");
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.NOT_FOUND)
    Map<String, String> notFound(NoteController.NotFound error) {
        return error("No note with this slug");
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.CONFLICT)
    Map<String, String> exists(NoteStore.NoteExists error) {
        return error("A note with this slug already exists");
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    Map<String, String> storeFailed(NoteStore.StoreFailed error) {
        return error("Storage is not available, try again");
    }

    private static Map<String, String> error(String message) {
        return Map.of("error", message);
    }
}
