# Changelog

## Unreleased

- `RunRequest` and `JobRunRequest` take `waitDefault = true`, which sends `wait=true` (20 s).
- `Run.pricing.finalChargeMicros` is typed.
- `Retry-After` is also read when it is an HTTP-date.
- `downloadMedia` percent-encodes spaces and non-ASCII characters in the path.
- `User-Agent` also names the Java version: `looot-kotlin/0.1.0 kotlin/<version> java/<version>`.
- Built with `-Xjdk-release=17`, so an API newer than JDK 17 cannot slip in.

## 0.1.0 (2026-11-06)

First release.

- One `Looot` client for the looot REST API. `suspend` functions on `java.net.http.HttpClient`, JSON with kotlinx.serialization, JDK 17 or newer.
- Core methods: `catalogOverview`, `publicCatalog`, `publicCatalogItem`, `search`, `inspect`, `run`, `runJob`, `getRun`, `listRuns`, `cancelRun`, `runAttempts`, `balance`.
- Extended methods: `discover`, `catalogEndpoints`, `comparePublicCatalog`, `whoami`, `listTopUps`, `ledger`, `capabilityRequest`, `downloadMedia`.
- Helpers: `waitForRun` (polls 1 s to 5 s) and `allRuns` (a `Flow` that follows the cursor).
- `LoootException` for every non-2xx answer, missing token, network error and timeout, with `code`, `retryable`, `retryHint`, `retryAfterSeconds` and the 402 `topUp` link.
- Retries 429, retryable 503s, network errors and timeouts twice by default with the same idempotency key. `maxRetries = 0` turns them off.
- Responses keep unknown keys in `raw` (a `JsonObject`). Status and outcome are open value classes.
- Sends `User-Agent: looot-kotlin/0.1.0 kotlin/<version>` and, with `agent`, `X-Looot-Agent`.
- `Transport` interface so tests run without a network.
