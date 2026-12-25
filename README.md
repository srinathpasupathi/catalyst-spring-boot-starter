# Spring Boot starter for Catalyst by Zoho

A small Spring Boot app that you can deploy to Catalyst by Zoho AppSail as it is, or use as a pattern to move your own Spring Boot app there.

I work on Catalyst at Zoho. This is my own example, not an official Zoho product.

**About Catalyst by Zoho:** it is an [agent-ready, full-stack cloud](https://catalyst.zoho.com/). One project brings front-end hosting, functions, app hosting, databases, file storage, sign-in, jobs, events and AI services. Coding agents can work with it through [agent skills](https://catalyst.zoho.com/catalyst-agent-skills.html), an [MCP server](https://docs.catalyst.zoho.com/en/ai-toolkit/catalyst-mcp-server/overview/) and a [CLI mode without prompts](https://docs.catalyst.zoho.com/en/ai-toolkit/ni-cli/motivation/).

What is in it:

- Spring Boot 4.2 with its built-in Tomcat, as one jar on the managed Java 17 runtime.
- One small feature: short notes with a name of their own, stored in Data Store through the Catalyst Java SDK.
- Maven Wrapper, so you need a JDK but no Maven.
- A [checklist](#move-your-own-spring-boot-app) for moving an app you already have.

## Status

Measured on 25 December 2026 in the Development environment (India data centre). The commands and outputs are in [RESULTS.md](RESULTS.md).

- **Run live:** the setup steps below, all routes, wrong input, a missing and a wrong key, slugs that differ only in case, 5000 characters in Hindi script, bodies with and without `Content-Length`, paging, and 18 rounds of 20 overlapping requests for one slug.
- **Tested locally only:** a lost answer to an insert, storage errors, and separate credentials for each request. The 39 automated tests run on Java 17 and use the real Catalyst Java SDK (2.6.0) against a small fake Data Store.
- **Not tested:** the Production environment, Windows, other Java versions, long uptime, and more than 20 requests at once.

## How it fits together

```
client -- X-API-Key --> AppSail (Java 17)
                          RequestGuard    API key, body size
                          NoteController  routes, validation
                          NoteStore       Java SDK calls
                            |
                          Data Store: SpringNote
```

## Quickest way

Clone this repo, open it in Claude Code, Codex or Cursor, and paste the prompt from [PROMPT.md](PROMPT.md).

## Deploy it yourself

You need a Catalyst project, the Catalyst CLI (`npm install -g zcatalyst-cli`, then `catalyst login`) and a JDK, version 17 or later. `java -version` has to work, or `JAVA_HOME` has to be set.

1. In the Catalyst console, open Data Store and create a table named `SpringNote`. The names have to match exactly.

   | Column | Type | Settings |
   |---|---|---|
   | `slug` | Var Char, 50 | **Is Unique**, Is Mandatory |
   | `note_text` | Text | Is Mandatory |
   | `created_ms` | BigInt | Is Mandatory |
   | `owner_token` | Var Char, 50 | Is Mandatory |

   The app uses admin scope, so no other role needs access. Clear the permissions of App User for this table.

2. Clone this repo. In its folder, copy the config (`copy` on Windows).

   ```sh
   cp spring_app/app-config.example.json spring_app/app-config.json
   ```

   Set `NOTES_API_KEY` in the new file to a long random value, for example from `openssl rand -hex 32`. Git ignores the file. The app does not accept keys shorter than 24 characters.

   On Windows, also change `./mvnw` to `mvnw.cmd` in the `predeploy` line.

3. Link the folder to your project. Check afterwards that the content of `catalyst.json` is unchanged. The project ID is in the [General settings](https://docs.catalyst.zoho.com/en/getting-started/set-up-a-catalyst-project/general-settings/) of your project, and the org ID is part of the [console URL](https://docs.catalyst.zoho.com/en/getting-started/catalyst-organizations/).

   ```sh
   catalyst init --org YOUR_ORG_ID -p YOUR_PROJECT_ID -ni
   ```

4. Deploy. The CLI first builds the jar with Maven, then uploads `spring_app/target/appsail` and prints the URL of the app. The first build downloads Maven and the libraries. In the test, the first deploy took about two minutes and later ones about one.

   ```sh
   catalyst deploy --only appsail:spring-boot-starter
   ```

5. Open `/health` on that URL. It answers `{"status":"ok"}`. The first answer after a deploy took about 2.5 seconds in the test, later ones about 0.1.

## Run it on your computer

Tests, in the folder `spring_app`:

```sh
./mvnw test
```

The app at `http://127.0.0.1:9000`, without Catalyst. Notes stay in memory and are lost when you stop it.

```sh
NOTES_API_KEY=local-key-for-trying-things ./mvnw spring-boot:test-run \
  -Dspring-boot.run.main-class=com.example.notes.LocalRun
```

In PowerShell, run `$env:NOTES_API_KEY="local-key-for-trying-things"` first, and then `.\mvnw.cmd spring-boot:test-run "-Dspring-boot.run.main-class=com.example.notes.LocalRun"`.

## API

```sh
URL=http://127.0.0.1:9000   # or your AppSail URL
KEY=local-key-for-trying-things

curl -X POST "$URL/notes" -H "X-API-Key: $KEY" -H "Content-Type: application/json" \
  -d '{"slug":"first-note","text":"Hello from Spring Boot"}'

curl "$URL/notes/first-note" -H "X-API-Key: $KEY"

curl "$URL/notes?limit=20&offset=0" -H "X-API-Key: $KEY"
```

| Route | What it does |
|---|---|
| `GET /`, `GET /health` | Open to everyone. They do not touch Data Store |
| `POST /notes` | Create. `slug` is 1 to 50 letters, digits or hyphens, `text` up to 5000 characters |
| `GET /notes/{slug}` | One note |
| `GET /notes?limit=20&offset=0` | Newest first. `more` says whether there is another page |

| Status | Meaning |
|---|---|
| 400 | The input is not valid |
| 401 | Missing or wrong key |
| 409 | The slug is taken. If the answer to an earlier try got lost, the note can be your own: read it and compare |
| 413 | The body is larger than 32 KB |
| 503 | Storage failed, or `NOTES_API_KEY` is not set up |

## The Catalyst Java SDK in Spring Boot

The SDK is not in Maven Central. `pom.xml` adds [the repository that the docs name](https://docs.catalyst.zoho.com/en/sdk/java/v1/serverless/appsail/implement-sdk-in-appsail/), `https://maven.zohodl.com`. The sample there shows an older version. This app uses 2.6.0.

Spring Boot uses `jakarta.servlet`, so pass the request headers to the SDK through `AuthHeaderProvider`:

```java
CatalystSDK.init((AuthHeaderProvider) request::getHeader);
ZCProject project = ZCProject.initProject("notes", ZCUserScope.ADMIN);
ZCQL.getInstance(project).executeQuery("SELECT ...");
```

Do this in every request, name the scope, and pass `project` to each service class. `NoteStore` also removes the credentials from the thread afterwards.

## Move your own Spring Boot app

- [ ] **Port.** Set `server.port=${X_ZOHO_CATALYST_LISTEN_PORT:9000}` and `server.address=0.0.0.0` in `application.properties`.
- [ ] **Start time.** AppSail stops an instance that [does not listen within 10 seconds](https://docs.catalyst.zoho.com/en/serverless/help/appsail/appsail-basics/) by default. Two options in `command` make the JVM start with less work: `-XX:TieredStopAtLevel=1` and `-XX:+UseSerialGC`. For a larger app, try `spring.main.lazy-initialization=true` and more `memory`, and do not run long migrations at the start. This small app was ready 1.4 seconds after its process started, with 512 MB.
- [ ] **Java version.** `stack` in `app-config.json` and `java.version` in `pom.xml` have to match. AppSail [has Java 8, 11, 17, 21 and 25](https://docs.catalyst.zoho.com/en/serverless/help/appsail/catalyst-managed-runtimes/key-concepts/). This app was tested with 17 only.
- [ ] **Build folder.** The CLI uploads everything in `build_path`. Let Maven put the runnable jar in a folder of its own, as `pom.xml` does here, not in `target` with all the class files.
- [ ] **Bodies without `Content-Length`.** AppSail forwarded request bodies in chunks, without that header, on 25 December 2026. Do not require it. Limit the size while reading, as `RequestGuard` does.
- [ ] **No lasting local disk.** Instances come and go, and there can be several at once. H2 files, uploads and sessions in memory get lost. Use Data Store for rows and Stratus for files.
- [ ] **Configuration.** Put settings in `env_variables` in `app-config.json` and read them with `${NAME}` in `application.properties`. Do not commit that file. Keep all variables in it, because a deploy can replace the ones that you added in the console.
- [ ] **Long requests.** AppSail stops a request [after 30 seconds](https://docs.catalyst.zoho.com/en/faq/serverless/appsail-resource-limits/) by default. Move longer work to a job function. `@Scheduled` methods run only while an instance is up, and in each instance: use Job Scheduling instead.
- [ ] **Health check.** Keep one open route that does not call a database, like `/health`. Use it after a deploy and for your uptime monitor.
- [ ] **Logs.** Spring Boot logs to standard output, which is what you want. In the console, open DevOps, then Logs, set Log Type to Application and [select the service](https://docs.catalyst.zoho.com/en/faq/serverless/appsail-execution-failed/). Standard error shows up there too.

## Things that can catch you out

- AppSail refuses some names for environment variables. On 25 December 2026, a deploy with `API_KEY` stopped with `environment_variables must not contain reserved keywords`. That is why this app uses `NOTES_API_KEY`.
- `platform` in `app-config.json` is `javase` for a jar with its own server. The WAR option is for apps without one.
- The SDK 2.6.0 needs Jackson 2.23. Spring Boot 4.2.1 would choose 2.21, so `pom.xml` sets `jackson-2-bom.version`. Spring's own JSON code uses Jackson 3 and is not affected.
- After a broken connection the SDK sends a call again, inserts too, and waits some seconds in between. An insert can then report a duplicate for your own row. The app stores a random `owner_token` in each row to tell the difference.
- ZCQL `=` ignores upper and lower case, but a unique column does not (measured on 25 December 2026 in the Development environment). The app stores every slug in lower case. Do the same with any key that people type.
- Two requests can ask for the same slug at the same time. The insert into the unique column decides, not a check beforehand. Without **Is Unique** on `slug`, both would be saved.
- In ZCQL, `LIMIT 1, 20` starts at the first row. One SELECT returns at most 300 rows by default.
- Notes that are added while you page move the others down, so a note can show up twice.
- Anyone with the API key can read and add everything. There are no users or roles.

## When not to use this

- Your app needs JPA, Hibernate or a JDBC database. Data Store has its own query language, ZCQL, and this starter has no JDBC part.
- Your app needs connections that stay open, such as WebSockets. A request has to finish within 30 seconds by default.
- You only need one or two small endpoints. A Catalyst function is less to look after.

## Limits

Limits of Catalyst itself that this repo mentions are defaults or what one test project showed, not fixed ceilings. Catalyst support can raise soft limits on request: write to support@zohocatalyst.com with your project, the limit and the number you need. See [Catalyst limits and how to raise them](https://github.com/srinathpasupathi/catalyst-examples/blob/main/limits.md).

## Related examples

- [catalyst-django-starter](https://github.com/srinathpasupathi/catalyst-django-starter): deploy a Django app, or move your own
- [catalyst-express-starter](https://github.com/srinathpasupathi/catalyst-express-starter): deploy an Express app, or move your own
- [catalyst-flask-starter](https://github.com/srinathpasupathi/catalyst-flask-starter): deploy a Flask app, or move your own
- [catalyst-crud-quickstart](https://github.com/srinathpasupathi/catalyst-crud-quickstart): start here: the smallest REST API with a database

All examples, sorted by what you want to build: [catalyst-examples](https://github.com/srinathpasupathi/catalyst-examples).

## License

MIT. `mvnw` and `mvnw.cmd` are part of Apache Maven Wrapper, under the Apache License 2.0.
