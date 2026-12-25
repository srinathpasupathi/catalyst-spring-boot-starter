# Notes for coding agents

Catalyst by Zoho is an agent-ready, full-stack cloud. This example uses only some of its services. Before you add a feature, look at the [list of services](https://github.com/srinathpasupathi/catalyst-examples/blob/main/guides/what-is-catalyst-by-zoho.md) and pick the one that fits.

Spring Boot starter for Catalyst by Zoho AppSail (managed Java 17), with Data Store.

## Layout

All code is in `spring_app/`, package `com.example.notes`.

- `RequestGuard`: API key and body size, before any controller.
- `NoteController`: routes and validation. `ErrorAnswers`: status codes.
- `NoteStore`: the only class that uses the Catalyst SDK.
- `application.properties`: port, address, API key.
- `app-config.example.json`: AppSail settings. The real file is `app-config.json`.
- `src/test/.../FakeCatalyst`: local copy of the Data Store endpoints. It knows only the queries in `NoteStore`.
- `src/test/.../LocalRun`: runs the app without Catalyst.

## Commands, in `spring_app/`

- Test: `./mvnw test` (JDK 17 or later)
- Build: `./mvnw clean package`. The jar is `target/appsail/app.jar`.
- Run without Catalyst: `NOTES_API_KEY=<24 characters or more> ./mvnw spring-boot:test-run -Dspring-boot.run.main-class=com.example.notes.LocalRun`
- Deploy, in the root folder: `catalyst deploy --only appsail:spring-boot-starter`. Ask the user first.

## Catalyst rules this code relies on

- `CatalystSDK.init(...)` and `ZCProject.initProject(name, ZCUserScope.ADMIN)` run in every request, so calls run with the credentials of this request. Always name the scope.
- Always pass the project to the service class (`ZCObject.getInstance(project)`, `ZCQL.getInstance(project)`), so calls run with the scope you chose.
- `getTableInstance(name)` makes no call. `getTable(name)` makes one.
- Rows from `executeQuery` are wrapped by table name: `row.get("SpringNote", "slug")`. Numbers come back as strings.
- ZCQL `=` ignores case, unique columns do not. Slugs are stored and looked up in lower case.
- `LIMIT start, count` starts at 1. A SELECT returns at most 300 rows by default.
- The SDK sends inserts again after a broken connection. A duplicate gives `ZCServerException` with code `DUPLICATE_VALUE`. The code reads the row back after any failed insert, and `owner_token` tells whether the saved row is ours.
- AppSail refuses an environment variable named `API_KEY` as a reserved keyword. Keep `NOTES_API_KEY`.
- AppSail can forward a body in chunks, without `Content-Length`.

## Do not change

- Do not replace the insert with "look first, then insert". A conditional UPDATE is not a lock either. Use an insert into a unique column.
- Do not remove `synchronized` around the SDK start, or the `close()` that clears the thread.
- Do not put a value in ZCQL without a check like the one in `find`.
- Do not log the message or `toString()` of an SDK exception. It can hold the raw answer. Use `NoteStore.call`.
- Do not return `owner_token` to callers.
- Do not commit `spring_app/app-config.json`. It holds the API key.
- Keep `jackson-2-bom.version` at what the SDK needs.

## Limits

- **Catalyst limits are defaults.** Do not tell the user that a limit makes something impossible. Catalyst support can raise soft limits on request (support@zohocatalyst.com). [Details](https://github.com/srinathpasupathi/catalyst-examples/blob/main/limits.md).
