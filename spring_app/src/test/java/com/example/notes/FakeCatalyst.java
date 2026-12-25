package com.example.notes;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;

/**
 * A small local copy of the Data Store endpoints that the real SDK calls. It answers only the
 * queries used in NoteStore. Numbers are returned as strings on purpose, and text is compared
 * without regard to case.
 */
final class FakeCatalyst {

    private static final String TABLE = "SpringNote";
    private static final Pattern FIND = Pattern.compile(
            "SELECT ([\\w, ]+) FROM " + TABLE + " WHERE slug = '([^']*)' LIMIT 1");
    private static final Pattern PAGE = Pattern.compile(
            "SELECT ([\\w, ]+) FROM " + TABLE + " ORDER BY created_ms DESC LIMIT (\\d+), (\\d+)");

    /** What AppSail adds to each request. The SDK reads the project and token here. */
    static final Map<String, String> REQUEST_HEADERS = Map.of(
            "X-ZC-ProjectId", "123",
            "X-ZC-Project-Key", "456",
            "X-ZC-Project-Domain", "example.invalid",
            "X-ZC-Environment", "Development",
            "X-ZC-Admin-Cred-Type", "token",
            "X-ZC-Admin-Cred-Token", "admin-token",
            "X-ZC-User-Cred-Type", "token",
            "X-ZC-User-Cred-Token", "user-token",
            "X-ZC-User-Type", "user");

    final List<Map<String, String>> rows = new CopyOnWriteArrayList<>();
    /** Path and Authorization header of each call. */
    final List<String> sent = new CopyOnWriteArrayList<>();
    volatile boolean loseNextInsertAnswer;
    volatile int refuseWith;

    private FakeCatalyst() {
    }

    /** Has to run before the SDK is used: it reads the address once. */
    static FakeCatalyst start() {
        try {
            FakeCatalyst fake = new FakeCatalyst();
            HttpServer server =
                    HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", fake::handle);
            server.setExecutor(Executors.newCachedThreadPool(task -> {
                Thread thread = new Thread(task, "fake-catalyst");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            System.setProperty("X_ZOHO_CATALYST_CONSOLE_URL",
                    "http://127.0.0.1:" + server.getAddress().getPort());
            return fake;
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    void reset() {
        rows.clear();
        sent.clear();
        loseNextInsertAnswer = false;
        refuseWith = 0;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        Object body = JSONValue.parse(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
        sent.add(path + " " + exchange.getRequestHeaders().getFirst("Authorization"));
        if (refuseWith != 0) {
            answer(exchange, refuseWith, error("REFUSED"));
        } else if (path.equals("/baas/v1/project/123/query")) {
            JSONArray found = query((String) ((JSONObject) body).get("query"));
            answer(exchange, found == null ? 400 : 200, found == null ? error("BAD_QUERY") : found);
        } else if (path.equals("/baas/v1/project/123/table/" + TABLE + "/row")) {
            JSONObject saved = insert((JSONObject) ((JSONArray) body).get(0));
            if (loseNextInsertAnswer) {
                loseNextInsertAnswer = false;
                exchange.close();
            } else if (saved == null) {
                answer(exchange, 409, error("DUPLICATE_VALUE"));
            } else {
                JSONArray data = new JSONArray();
                data.add(saved);
                answer(exchange, 200, data);
            }
        } else {
            answer(exchange, 404, error("NOT_FOUND"));
        }
    }

    private synchronized JSONObject insert(JSONObject row) {
        Map<String, String> text = new LinkedHashMap<>();
        for (String column : List.of("slug", "note_text", "created_ms", "owner_token")) {
            text.put(column, row.get(column).toString());
        }
        if (rows.stream().anyMatch(old -> old.get("slug").equals(text.get("slug")))) {
            return null;
        }
        rows.add(text);
        JSONObject saved = new JSONObject(text);
        saved.put("ROWID", "1");
        return saved;
    }

    private JSONArray query(String zcql) {
        Matcher find = FIND.matcher(zcql);
        Matcher page = PAGE.matcher(zcql);
        List<Map<String, String>> found;
        String columns;
        if (find.matches()) {
            columns = find.group(1);
            found = rows.stream()
                    .filter(row -> row.get("slug").equalsIgnoreCase(find.group(2))).limit(1).toList();
        } else if (page.matches()) {
            columns = page.group(1);
            int start = Integer.parseInt(page.group(2));
            int count = Integer.parseInt(page.group(3));
            if (start < 1 || count > 300) {
                return null;
            }
            Comparator<Map<String, String>> oldestFirst =
                    Comparator.comparingLong(row -> Long.parseLong(row.get("created_ms")));
            found = rows.stream().sorted(oldestFirst.reversed()).skip(start - 1).limit(count).toList();
        } else {
            return null;
        }
        JSONArray answer = new JSONArray();
        for (Map<String, String> row : found) {
            JSONObject shown = new JSONObject();
            for (String column : columns.split(", ")) {
                shown.put(column, row.get(column));
            }
            JSONObject wrapped = new JSONObject();
            wrapped.put(TABLE, shown);
            answer.add(wrapped);
        }
        return answer;
    }

    private static JSONObject error(String code) {
        JSONObject error = new JSONObject();
        error.put("error_code", code);
        error.put("message", "secret-raw-answer");
        return error;
    }

    private static void answer(HttpExchange exchange, int status, Object data) throws IOException {
        JSONObject body = new JSONObject();
        body.put("status", status == 200 ? "success" : "failure");
        body.put("data", data);
        byte[] bytes = body.toJSONString().getBytes(UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
