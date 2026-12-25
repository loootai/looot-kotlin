# looot for Kotlin

[![CI](https://github.com/loootai/looot-kotlin/actions/workflows/ci.yml/badge.svg)](https://github.com/loootai/looot-kotlin/actions/workflows/ci.yml) [![License](https://img.shields.io/github/license/loootai/looot-kotlin)](LICENSE) [![Docs](https://img.shields.io/badge/docs-docs.looot.ai-12A06A)](https://docs.looot.ai)

The Kotlin client for the [looot](https://looot.ai) API. looot is one gateway to 300+ data
providers (email find and verify, company enrichment, SERP data, social profiles, web scraping)
with one token and one prepaid balance.

Every call is a `suspend` function. It runs on `java.net.http.HttpClient` and
kotlinx.serialization, with no other HTTP dependency. JDK 17 or newer. `java.net.http` is not in the
Android SDK, so on Android pass your own `Transport` (for example one built on OkHttp).

## Install

```kotlin
dependencies {
    implementation("ai.looot:looot-kotlin:0.1.0")
}
```

The package is not on Maven Central yet. Until it is, run `./gradlew publishToMavenLocal` in this
repo and add `mavenLocal()` to your repositories.

Create an API key at [looot.ai](https://looot.ai) (Settings, API keys) and export it:

```bash
export LOOOT_TOKEN=...
```

## Quickstart

Search the catalog, inspect the endpoint, check the balance, then verify an email. `Fallback.ON`
lets looot try the next provider on a miss. The run is paid.

```kotlin
import ai.looot.*

suspend fun main() {
    val looot = Looot() // reads LOOOT_TOKEN

    val row = looot.search(SearchParams(q = "verify an email", prefer = Prefer.CHEAPEST)).endpoints.first()
    val op = looot.inspect(row.endpointId!!)
    println("${row.provider} ${row.estimatedPrice} ${op.inputSchema}")

    val balance = looot.balance()
    if ((balance.available ?: 0.0) < 0.05) {
        println("Add credit: ${balance.topUpLink?.url()}")
        return
    }

    try {
        val run = looot.runJob(
            JobRunRequest(
                job = row.capability!!, // "people.email.verify"
                input = jsonObjectOf("email" to "jane.doe@example.com"),
                fallback = Fallback.ON,
                wait = 30,
            ),
        )
        println("${run.status} ${run.outcome} ${run.result}")
        run.error?.let { println("${it.code}: ${it.retryHint}") }
    } catch (e: LoootException) {
        println("${e.status} ${e.code} ${e.message} ${e.requestId}")
    }
}
```

Browsing the catalog is free and needs no token: `catalogOverview()`, `publicCatalog()` and
`publicCatalogItem(id)`.

## Read the run, not the HTTP status

A run that failed is not an exception. `run` and `runJob` return it with status `failed` and
`error` set, even when the gateway answered HTTP 201. A `completed` run can still be a `miss`.

```kotlin
val error = run.error
if (error != null) println("${error.code} ${error.retryHint}") // show retryHint to the user as is
```

`run.isSuccess` is true for a completed run with no error. `run.isTerminal` tells a polling loop
when to stop.

## Errors

Every non-2xx answer is a `LoootException`, and so are a missing token, a network failure and a
timeout (`status` 0, code `network_error` or `timeout`).

```kotlin
try {
    looot.run(RunRequest(endpointId = "icypeas-email-verify", input = jsonObjectOf("email" to "jane.doe@example.com")))
} catch (e: LoootException) {
    when {
        e.code == "insufficient_balance" -> println("Add credit: ${e.topUp?.url()}") // then run again with a new key
        e.retryable -> println("Try later, same key: ${e.retryAfterSeconds}")
        else -> println("${e.status} ${e.code} ${e.message} ${e.requestId}")
    }
}
```

Fields: `status`, `code`, `message`, `requestId`, `retryable`, `retryHint`, `retryAfterSeconds`,
`topUp` and the decoded `body`. The token never appears in an exception or in `looot.toString()`.

## Idempotency and retries

Every `run` and `runJob` sends an idempotency key. Pass your own, built from your record
(`lead-4821-email`), so a crashed worker replays the first run instead of paying twice. With no
key the SDK sends `sdk-<uuid v4>`.

The client retries 429, the retryable 503 codes, network errors and timeouts up to 2 times with
the same key. It waits `Retry-After` when the gateway sends it (capped at 30 s), else a short
backoff. It never retries other 4xx answers. `maxRetries = 0` turns retries off.

After a failed run, or a 402, run again with a new key. The same key only replays the first
answer.

## Options

```kotlin
val looot = Looot(
    token = System.getenv("MY_LOOOT_TOKEN"), // default: LOOOT_TOKEN
    baseUrl = "http://localhost:8787",        // default: https://api.looot.ai
    timeout = 90.seconds,                     // per request, default 75 s
    maxRetries = 0,                           // default 2
    agent = "my-app",                         // sent as X-Looot-Agent, analytics only
    transport = myTransport,                  // for tests or proxies
)
```

`token = ""` means no token, even when `LOOOT_TOKEN` is set. Free routes never send the token.

## Responses keep unknown keys

Response types such as `Run`, `SearchResult` and `Balance` expose the fields the API documents as
properties. `raw` on each one is the whole decoded `JsonObject`, and `response["field"]` reads any
other key, so a field the gateway adds later is still reachable. `RunStatus` and `RunOutcome` are
value classes, not enums, so a new status does not crash a client.

## Methods

| Method | Route | Token scope | Cost |
| --- | --- | --- | --- |
| `catalogOverview(params)` | `GET /v1/catalog/overview` | none | free |
| `publicCatalog(params)` | `GET /v1/public-catalog` | none | free |
| `publicCatalogItem(id)` | `GET /v1/public-catalog/{id}` | none | free |
| `comparePublicCatalog(ids)` | `POST /v1/public-catalog/compare` | none | free |
| `search(params)` | `GET /v1/catalog/search` | `catalog.read` | free |
| `discover(params)` | `GET /v1/discover` | `catalog.read` | free |
| `catalogEndpoints(params)` | `GET /v1/catalog/endpoints` | `catalog.read` | free |
| `inspect(endpointId)` | `GET /v1/operations/{id}` | `catalog.read` | free |
| `run(request)` | `POST /v1/runs` | `runs.execute` | paid |
| `runJob(request)` | `POST /v1/runs` with `job:<id>` | `runs.execute` | paid |
| `getRun(runId, params)` | `GET /v1/runs/{id}` | `runs.read` | free |
| `listRuns(params)` | `GET /v1/runs` | `runs.read` | free |
| `allRuns(params)` | `GET /v1/runs`, every page, as a `Flow` | `runs.read` | free |
| `waitForRun(runId)` | `GET /v1/runs/{id}` until terminal | `runs.read` | free |
| `cancelRun(runId)` | `POST /v1/runs/{id}/cancel` | `runs.execute` | free |
| `runAttempts(runId)` | `GET /v1/runs/{id}/attempts` | `runs.read` | free |
| `balance()` | `GET /v1/balance` | `usage.read` | free |
| `whoami()` | `GET /v1/whoami` | `organizations.read` | free |
| `listTopUps()` | `GET /v1/top-ups` | `usage.read` | free |
| `ledger(params)` | `GET /v1/ledger` | `usage.read` | free |
| `capabilityRequest(params)` | `POST /v1/capability-requests` | any | free |
| `downloadMedia(path)` | `GET <result.media.downloadPath>` | any | free |

Params classes have defaults for every field. Unset fields are not sent.

`wait` is a number of seconds, 0 to 60. `waitDefault = true` waits the gateway's default window
(20 s).

`runJob` puts `prefer` into `fallback.prefer`, which turns fallback on. With neither `prefer` nor
`fallback`, a job run does not fall back. Take job ids from `catalogOverview()` or a search row's
`capability`, never guess one.

To top up, show the user `balance().topUpLink?.url()`. An agent token cannot open a payment.

`waitForRun` has no timeout of its own. Wrap it: `withTimeout(2.minutes) { looot.waitForRun(id) }`.

## Develop

```bash
./gradlew build
bash scripts/leak-scan.sh .
git config core.hooksPath .githooks   # runs the leak scan before each commit
```

Tests inject a fake `Transport`. No test calls the live API.

## Links

- Docs: https://docs.looot.ai
- API reference: https://docs.looot.ai/reference
- Run errors: https://docs.looot.ai/errors/run-errors
- Agent guide: https://looot.ai/skill.md
- Other SDKs: [looot-js](https://github.com/loootai/looot-js), [looot-python](https://github.com/loootai/looot-python), [looot-go](https://github.com/loootai/looot-go), [looot-java](https://github.com/loootai/looot-java)

## License

MIT. See [LICENSE](LICENSE).
