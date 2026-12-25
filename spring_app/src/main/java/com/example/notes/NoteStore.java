package com.example.notes;

import com.catalyst.config.ZCThreadLocal;
import com.zc.api.APIConstants.ZCUserScope;
import com.zc.auth.AuthHeaderProvider;
import com.zc.auth.CatalystSDK;
import com.zc.common.ZCProject;
import com.zc.component.object.ZCObject;
import com.zc.component.object.ZCRowObject;
import com.zc.component.zcql.ZCQL;
import com.zc.exception.ZCException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The only class that talks to Catalyst. Make one for each request and close it. */
final class NoteStore implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(NoteStore.class);
    private static final String TABLE = "SpringNote";
    private static final String COLUMNS = "slug, note_text, created_ms, owner_token";

    private final ZCProject project;

    private NoteStore(ZCProject project) {
        this.project = project;
    }

    /**
     * Starts the SDK with the credentials of this request. Admin scope: callers use an API key, so
     * there is no Catalyst user whose table permissions could apply.
     */
    static NoteStore forRequest(HttpServletRequest request) {
        return call("Catalyst SDK did not start", () -> {
            // One at a time: the docs do not say that starting the SDK is safe in parallel.
            synchronized (NoteStore.class) {
                CatalystSDK.init((AuthHeaderProvider) request::getHeader);
                return new NoteStore(ZCProject.initProject("notes", ZCUserScope.ADMIN));
            }
        });
    }

    /** Removes the credentials from this thread, which will serve other requests. */
    @Override
    public void close() {
        ZCThreadLocal.clearAllKeys();
    }

    /** The unique column `slug` decides who gets the slug. */
    Note add(String slug, String text) {
        Note note = new Note(slug, text, System.currentTimeMillis());
        String ownerToken = UUID.randomUUID().toString();
        ZCRowObject row = ZCRowObject.getInstance();
        row.set("slug", note.slug());
        row.set("note_text", note.text());
        row.set("created_ms", note.createdMs());
        row.set("owner_token", ownerToken);
        try {
            call("Insert failed", () -> {
                ZCRowObject saved =
                        ZCObject.getInstance(project).getTableInstance(TABLE).insertRow(row);
                if (saved == null || saved.get("ROWID") == null) {
                    throw new IllegalStateException("no ROWID in the answer");
                }
                return saved;
            });
        } catch (StoreFailed error) {
            // The insert may have worked although the answer got lost. The SDK then sends it
            // again and reports our own row as a duplicate.
            ZCRowObject saved = find(slug).orElseThrow(() -> error);
            if (!ownerToken.equals(saved.get(TABLE, "owner_token"))) {
                throw new NoteExists();
            }
        }
        return note;
    }

    Optional<Note> get(String slug) {
        return find(slug).map(NoteStore::toNote);
    }

    List<Note> newest(int limit, int offset) {
        // The first row is number 1 in ZCQL. One SELECT returns at most 300 rows.
        return query("SELECT " + COLUMNS + " FROM " + TABLE
                + " ORDER BY created_ms DESC LIMIT " + (offset + 1) + ", " + limit)
                .stream().map(NoteStore::toNote).toList();
    }

    private Optional<ZCRowObject> find(String slug) {
        // The controller lets only these characters through. Check again here, because the value
        // goes into a query.
        if (!slug.matches("[a-z0-9-]+")) {
            throw new IllegalArgumentException("slug is not safe to use in a query");
        }
        return query("SELECT " + COLUMNS + " FROM " + TABLE + " WHERE slug = '" + slug + "' LIMIT 1")
                .stream().findFirst();
    }

    private List<ZCRowObject> query(String zcql) {
        return call("Query failed", () -> {
            List<ZCRowObject> rows = ZCQL.getInstance(project).executeQuery(zcql);
            for (ZCRowObject row : rows) {
                if (row.get(TABLE, "slug") == null) {
                    throw new IllegalStateException("not a row of " + TABLE);
                }
            }
            return rows;
        });
    }

    private static Note toNote(ZCRowObject row) {
        // Numbers come back from Data Store as strings.
        return new Note(
                String.valueOf(row.get(TABLE, "slug")),
                String.valueOf(row.get(TABLE, "note_text")),
                Long.parseLong(String.valueOf(row.get(TABLE, "created_ms"))));
    }

    /** SDK methods throw `Exception`. Log only the code and status, because messages can hold the raw answer. */
    static <T> T call(String what, Callable<T> action) {
        try {
            return action.call();
        } catch (Exception error) {
            if (error instanceof ZCException sdk) {
                log.warn("{}: {} (status {})", what, sdk.getCode(), sdk.getStatus());
            } else {
                log.warn("{}: {}", what, error.getClass().getSimpleName());
            }
            throw new StoreFailed();
        }
    }

    static class NoteExists extends RuntimeException {
    }

    static class StoreFailed extends RuntimeException {
    }
}
