package com.example.notes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** The whole app with the real Catalyst Java SDK, against a fake Data Store. */
@SpringBootTest(
        webEnvironment = WebEnvironment.DEFINED_PORT,
        properties = {"X_ZOHO_CATALYST_LISTEN_PORT=0", "NOTES_API_KEY=" + NotesTest.KEY})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
class NotesTest {

    static final String KEY = "test-key-that-is-long-enough";
    static final FakeCatalyst fake = FakeCatalyst.start();

    @Autowired MockMvc mvc;
    @LocalServerPort int port;

    @BeforeEach
    void reset() {
        fake.reset();
    }

    // MockMvc handles requests on the thread of the test, one after the other.

    @Test
    void createReadAndList() throws Exception {
        MockHttpServletResponse created = add("First-Note", "  It's here\nLine 2 ");
        assertThat(created.getStatus()).isEqualTo(201);
        JSONObject note = json(created);
        assertThat(note).containsEntry("slug", "first-note").containsEntry("text", "It's here\nLine 2");
        assertThat(json(get("/notes/FIRST-note"))).isEqualTo(note);
        assertThat(json(get("/notes"))).containsEntry("notes", list(note)).containsEntry("more", false);
        assertThat(get("/notes/other").getStatus()).isEqualTo(404);
    }

    @Test
    void aSlugCanBeUsedOnce() throws Exception {
        assertThat(add("first-note", "one").getStatus()).isEqualTo(201);
        assertThat(add("first-note", "two").getStatus()).isEqualTo(409);
        assertThat(add("FIRST-NOTE", "three").getStatus()).isEqualTo(409);
        assertThat(fake.rows).extracting(row -> row.get("note_text")).containsExactly("one");
    }

    @Test
    void pagesHaveNoGapAndNoRepeat() throws Exception {
        for (int number = 0; number < 5; number++) {
            fake.rows.add(Map.of("slug", "n" + number, "note_text", "x",
                    "created_ms", "" + number, "owner_token", "t"));
        }
        List<Object> seen = new ArrayList<>();
        boolean more = true;
        while (more) {
            JSONObject page = json(get("/notes?limit=2&offset=" + seen.size()));
            for (Object note : (JSONArray) page.get("notes")) {
                seen.add(((JSONObject) note).get("slug"));
            }
            more = (boolean) page.get("more");
        }
        assertThat(seen).containsExactly("n4", "n3", "n2", "n1", "n0");
    }

    @Test
    void theOwnerTokenIsNeverShown() throws Exception {
        String answers = add("first-note", "Hello").getContentAsString()
                + get("/notes").getContentAsString() + get("/notes/first-note").getContentAsString();
        assertThat(answers).contains("Hello").doesNotContain(fake.rows.get(0).get("owner_token"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "{", "[]", "null", "\"text\"",
        "{\"slug\":\"a\"}",
        "{\"slug\":\"a\",\"text\":\"   \"}",
        "{\"slug\":\"a\",\"text\":{}}",
        "{\"slug\":\"a\",\"text\":\"x\",\"extra\":1}",
        "{\"text\":\"x\"}",
        "{\"slug\":\"\",\"text\":\"x\"}",
        "{\"slug\":\"-a\",\"text\":\"x\"}",
        "{\"slug\":\"a' OR '1'='1\",\"text\":\"x\"}",
        "{\"slug\":\"a\\n\",\"text\":\"x\"}"})
    void badInputIsRefused(String body) throws Exception {
        assertThat(post(body).getStatus()).isEqualTo(400);
        assertThat(fake.sent).isEmpty();
    }

    @Test
    void textAndSlugHaveALimit() throws Exception {
        assertThat(add("a", "x".repeat(5000)).getStatus()).isEqualTo(201);
        assertThat(add("b", "x".repeat(5001)).getStatus()).isEqualTo(400);
        assertThat(add("x".repeat(51), "x").getStatus()).isEqualTo(400);
        assertThat(add("c", "x".repeat(40_000)).getStatus()).isEqualTo(413);
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit=0", "limit=101", "limit=a", "offset=-1", "offset=10001"})
    void badPageNumbersAreRefused(String query) throws Exception {
        assertThat(get("/notes?" + query).getStatus()).isEqualTo(400);
        assertThat(fake.sent).isEmpty();
    }

    @Test
    void aQuoteNeverReachesAQuery() throws Exception {
        assertThat(get("/notes/a'b").getStatus()).isEqualTo(400);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        FakeCatalyst.REQUEST_HEADERS.forEach(request::addHeader);
        try (NoteStore store = NoteStore.forRequest(request)) {
            assertThatThrownBy(() -> store.get("a'b")).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(fake.sent).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "wrong", "test-key-that-is-long-enougH"})
    void notesNeedTheKey(String key) throws Exception {
        for (String path : List.of("/notes", "/notes/first-note", "/notes/", "//notes")) {
            var request = MockMvcRequestBuilders.get(URI.create("http://localhost" + path));
            if (!key.isEmpty()) {
                request.header("X-API-Key", key);
            }
            assertThat(send(request, null).getStatus()).as(path).isEqualTo(401);
        }
        assertThat(send(MockMvcRequestBuilders.post("/notes")
                .contentType(MediaType.APPLICATION_JSON).content("{}"), null).getStatus()).isEqualTo(401);
        assertThat(fake.sent).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "replace-me"})
    void aMissingOrShortApiKeySettingOpensNothing(String key) throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/notes");
        request.addHeader("X-API-Key", key);
        var response = new MockHttpServletResponse();
        new RequestGuard(key).doFilter(request, response, (a, b) -> {
            throw new AssertionError("the request got through");
        });
        assertThat(response.getStatus()).isEqualTo(503);
    }

    @Test
    void homeAndHealthAreOpen() throws Exception {
        for (String path : List.of("/", "/health")) {
            assertThat(mvc.perform(MockMvcRequestBuilders.get(path)).andReturn().getResponse()
                    .getStatus()).isEqualTo(200);
        }
        assertThat(fake.sent).isEmpty();
    }

    @Test
    void eachRequestUsesItsOwnCredentials() throws Exception {
        for (String token : List.of("token-one", "token-two")) {
            fake.sent.clear();
            Map<String, String> headers = new HashMap<>(FakeCatalyst.REQUEST_HEADERS);
            headers.put("X-ZC-Admin-Cred-Token", token);
            var request = MockMvcRequestBuilders.get("/notes").header("X-API-Key", KEY);
            headers.forEach(request::header);
            assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(200);
            assertThat(fake.sent)
                    .containsExactly("/baas/v1/project/123/query Zoho-oauthtoken " + token);
        }
        // Without the Catalyst headers there are no credentials, so nothing is sent.
        fake.sent.clear();
        var bare = MockMvcRequestBuilders.get("/notes").header("X-API-Key", KEY);
        assertThat(mvc.perform(bare).andReturn().getResponse().getStatus()).isEqualTo(503);
        assertThat(fake.sent).isEmpty();
    }

    @Test
    void noCredentialsStayOnTheThread() throws Exception {
        get("/notes");
        assertThat(com.catalyst.config.ZCThreadLocal.getValue("CATALYST_AUTH")).isNull();
    }

    @Test
    void aLostAnswerToASavedNoteIsStillASuccess() throws Exception {
        fake.loseNextInsertAnswer = true;
        assertThat(add("first-note", "Hello").getStatus()).isEqualTo(201);
        assertThat(fake.rows).hasSize(1);
        // The SDK sent the insert again by itself and got a duplicate for our own row.
        assertThat(fake.sent).filteredOn(call -> call.contains("/row ")).hasSizeGreaterThan(1);
    }

    @Test
    void storageErrorsGive503AndLogNoRawAnswer(CapturedOutput output) throws Exception {
        for (int status : new int[] {400, 401, 429, 500}) {
            fake.refuseWith = status;
            assertThat(add("first-note", "Hello").getStatus()).as("" + status).isEqualTo(503);
            assertThat(get("/notes").getStatus()).as("" + status).isEqualTo(503);
        }
        assertThat(output).contains("REFUSED (status 429)").doesNotContain("secret-raw-answer");
    }

    // These go over HTTP to the running server.

    @Test
    void listensOnTheCatalystPort() throws Exception {
        assertThat(port).isNotIn(0, 9000);
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/health"));
        assertThat(http(request.build()).body()).isEqualTo("{\"status\":\"ok\"}");
    }

    @Test
    void aBodyInChunksWithoutContentLength() throws Exception {
        // AppSail forwards requests like this.
        assertThat(http(chunked("{\"slug\":\"chunks\",\"text\":\"Hello\"}")).statusCode()).isEqualTo(201);
        assertThat(http(chunked("{\"slug\":\"big\",\"text\":\"" + "x".repeat(40_000) + "\"}"))
                .statusCode()).isEqualTo(413);
        // Valid JSON, but too many spaces after it.
        String padded = "{\"slug\":\"padded\",\"text\":\"Hello\"}" + " ".repeat(40_000);
        assertThat(http(chunked(padded)).statusCode()).isEqualTo(413);
        assertThat(fake.rows).extracting(row -> row.get("slug")).containsExactly("chunks");
    }

    @Test
    void twentyRequestsForOneSlug() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            List<Callable<HttpResponse<String>>> calls = new ArrayList<>();
            for (int number = 0; number < 20; number++) {
                HttpRequest request = chunked("{\"slug\":\"race\",\"text\":\"" + number + "\"}");
                calls.add(() -> http(request));
            }
            List<String> winners = new ArrayList<>();
            int conflicts = 0;
            for (var call : pool.invokeAll(calls)) {
                if (call.get().statusCode() == 201) {
                    winners.add(call.get().body());
                } else if (call.get().statusCode() == 409) {
                    conflicts++;
                }
            }
            assertThat(conflicts).isEqualTo(19);
            assertThat(winners).containsExactly(get("/notes/race").getContentAsString());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelRequestsAllGetTheirCredentials() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            List<Callable<Integer>> calls = Collections.nCopies(2000, () -> get("/notes").getStatus());
            for (var call : pool.invokeAll(calls)) {
                assertThat(call.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(fake.sent).hasSize(2000)
                .containsOnly("/baas/v1/project/123/query Zoho-oauthtoken admin-token");
    }

    private MockHttpServletResponse add(String slug, String text) throws Exception {
        return post(new JSONObject(Map.of("slug", slug, "text", text)).toJSONString());
    }

    private MockHttpServletResponse post(String body) throws Exception {
        return send(MockMvcRequestBuilders.post("/notes")
                .contentType(MediaType.APPLICATION_JSON).content(body), KEY);
    }

    private MockHttpServletResponse get(String path) throws Exception {
        return send(MockMvcRequestBuilders.get(path), KEY);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String key)
            throws Exception {
        if (key != null) {
            request.header("X-API-Key", key);
        }
        FakeCatalyst.REQUEST_HEADERS.forEach(request::header);
        return mvc.perform(request).andReturn().getResponse();
    }

    private HttpRequest chunked(String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/notes"))
                .version(HttpClient.Version.HTTP_1_1)
                .header("X-API-Key", KEY)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body.getBytes())));
        FakeCatalyst.REQUEST_HEADERS.forEach(request::header);
        return request.build();
    }

    private static HttpResponse<String> http(HttpRequest request) throws Exception {
        return HttpClient.newHttpClient().send(request, BodyHandlers.ofString());
    }

    private static JSONObject json(MockHttpServletResponse response) throws Exception {
        return (JSONObject) JSONValue.parse(response.getContentAsString());
    }

    private static JSONArray list(Object item) {
        JSONArray list = new JSONArray();
        list.add(item);
        return list;
    }
}
