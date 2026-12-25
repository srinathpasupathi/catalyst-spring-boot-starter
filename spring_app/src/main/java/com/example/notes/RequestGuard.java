package com.example.notes;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;

/** Checks the API key and limits the body, before any controller runs. */
@Component
class RequestGuard extends OncePerRequestFilter {

    static final int MAX_BODY_BYTES = 32 * 1024;
    private static final int MIN_KEY_LENGTH = 24;
    private static final Set<String> OPEN_PATHS = Set.of("/", "/health");

    private final String apiKey;

    RequestGuard(@Value("${notes.api-key}") String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!OPEN_PATHS.contains(request.getRequestURI())) {
            // A short key also covers the placeholder in the example config.
            if (apiKey.length() < MIN_KEY_LENGTH) {
                refuse(response, 503, "NOTES_API_KEY is not set up");
                return;
            }
            String given = request.getHeader("X-API-Key");
            if (given == null
                    || !MessageDigest.isEqual(given.getBytes(UTF_8), apiKey.getBytes(UTF_8))) {
                refuse(response, 401, "Missing or wrong X-API-Key");
                return;
            }
        }
        // Counts the bytes while they are read. This also works for a body that is
        // sent in chunks, without a Content-Length header.
        chain.doFilter(new ContentCachingRequestWrapper(request, MAX_BODY_BYTES) {
            @Override
            protected void handleContentOverflow(int limit) {
                throw new BodyTooLarge();
            }
        }, response);
    }

    private static void refuse(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    static class BodyTooLarge extends RuntimeException {
    }
}
