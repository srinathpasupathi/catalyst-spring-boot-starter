# Test results

What happened when this starter ran on a real Catalyst project, on 25 December 2026.
I work on Catalyst at Zoho. The tests were run with Claude Code.

## Setup

| | |
|---|---|
| Catalyst environment | Development, India data centre |
| App | AppSail, stack `java17`, platform `javase` (it ran Java 17.0.21.1), 512 MB |
| Deployed from | A Mac, with JDK 17 and Catalyst CLI 1.27.2 |
| Data | Made-up notes |

One morning and one app, so treat the timings as examples, not as a guarantee.

## Setup time

From a fresh copy of the repo to the first answer, with the table already there and nothing downloaded for Maven yet:

| Step | Time |
|---|---|
| `catalyst init` | 2 s |
| `catalyst deploy`, with the first Maven build | 113 s |
| First answer from `/health` | 2.3 s |

Creating the table and the API key by hand comes on top. Later deploys took about 60 seconds. The jar was 27 MB.

```
$ catalyst deploy --only appsail:spring-boot-starter
> ./mvnw -q -DskipTests clean package
✔ DEPLOYMENT SUCCESSFUL: spring-boot-starter
ℹ APPSAIL URL          : <your URL>
$ curl <your URL>/health
{"status":"ok"}
```

## Start time

AppSail expects an app to listen within 10 seconds.

| | |
|---|---|
| First answer after each of 3 deploys | 2.3, 2.5 and 2.6 s |
| Log line of Spring Boot | `Started Application in 1.056 seconds (process running for 1.388)` |
| First note after a start | 0.9 s |
| Later answers from `/health` | about 0.12 s |
| A page of 20 notes | 0.13 to 0.17 s |

## What failed first

- An environment variable with the name `API_KEY` is refused, with `HTTP Error: 400, environment_variables must not contain reserved keywords`. This was seen with the same settings in a Python app. This app uses `NOTES_API_KEY`.
- A body with valid JSON and too many spaces after it got a 500 instead of a 413. That is fixed, and a test covers it.

## Routes

| Request | Answer |
|---|---|
| `GET /` and `GET /health`, no key | 200 |
| `GET /notes` and `POST /notes`, missing or wrong key | 401 `Missing or wrong X-API-Key` |
| New note with a quote, a line break, Hindi text and an emoji | 201, and the same text came back |
| Same slug again, also in other upper and lower case | 409 `A note with this slug already exists` |
| 5000 characters in Hindi script | 201, and the same text came back |
| Unknown slug | 404 |
| A quote in the slug, a space, 51 characters, no text, 5001 characters | 400 |
| Broken JSON | 400 |
| Form data | 415 |
| 32,768 bytes, with and without `Content-Length` | Accepted |
| 32,769, 40,000 and 2,000,000 bytes, with and without `Content-Length` | 413 `Body is too large` |
| Paging by 3 through 25 notes | Each note once, newest first |

A number as `text` is accepted and stored as text.

## 20 requests at once for one slug

18 rounds, each with 20 requests that started together:

| Answer | Count |
|---|---|
| 201 | 18, one in each round |
| 409 | 342 |
| 429 or 5xx | 0 |

In each round, the saved note was the one that got the 201. The slowest answer of a round came after 0.3 to 0.4 seconds in 16 rounds, after 1.6 seconds in one and after 8.2 seconds in one. The cause of the 8.2 seconds is not known.

## Logs

Standard output and standard error both arrived as application logs of the service. A refused duplicate leaves this line, without any request data:

```
WARN ... com.example.notes.NoteStore : Insert failed: DUPLICATE_VALUE (status 409)
```

## Local tests

```
$ ./mvnw -B clean package
Tests run: 39, Failures: 0, Errors: 0, Skipped: 0
```

The steps of the GitHub Actions workflow were also run one by one in a clean copy, on a Mac. Removing the `owner_token` check on purpose made 2 tests fail.
