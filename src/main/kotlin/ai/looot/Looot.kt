package ai.looot

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLDecoder
import java.net.http.HttpTimeoutException
import java.util.UUID
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The gateway used when no base URL is given. */
public const val DEFAULT_BASE_URL: String = "https://api.looot.ai"

private const val MAX_RETRY_WAIT_SECONDS = 30.0

/**
 * The looot client. Every call is a `suspend` function.
 *
 * ```kotlin
 * val looot = Looot() // reads LOOOT_TOKEN
 * val run = looot.runJob(JobRunRequest(
 *     job = "people.email.find",
 *     fallback = Fallback.ON,
 *     wait = 30,
 *     input = jsonObjectOf("first_name" to "Jane", "last_name" to "Doe", "domain" to "example.com"),
 * ))
 * ```
 *
 * Throws [LoootException] for every non-2xx answer. A failed run is returned, not thrown.
 */
public class Looot(
    /** Bearer token. Null reads `LOOOT_TOKEN`. An empty string means no token. */
    token: String? = null,
    /** Gateway base URL. Trailing slashes are stripped. */
    baseUrl: String = DEFAULT_BASE_URL,
    /** Per-request timeout. */
    private val timeout: Duration = 75.seconds,
    /** Automatic retries for 429, retryable 503, network errors and timeouts. 0 turns them off. */
    private val maxRetries: Int = 2,
    /** App or agent name, sent as `X-Looot-Agent` (at most 64 characters). Analytics only. */
    agent: String? = null,
    /** Replace to test without a network or to route through a proxy. */
    private val transport: Transport = JavaHttpTransport(),
    /** Environment lookup, replaced in tests. */
    env: (String) -> String? = { System.getenv(it) },
) {
    private val token: String? = (token ?: env("LOOOT_TOKEN"))?.trim()?.takeIf { it.isNotEmpty() }
    private val baseUrl: String = baseUrl.trimEnd('/')
    private val agent: String? = agent?.trim()?.takeIf { it.isNotEmpty() }?.take(64)
    private val userAgent: String = "looot-kotlin/$VERSION kotlin/${KotlinVersion.CURRENT} java/${System.getProperty("java.specification.version")}"

    // The token stays out of toString on purpose.
    override fun toString(): String = "Looot(baseUrl=$baseUrl)"

    // ---------- free routes, no token ----------

    /** Maps the catalog: categories by default, matching jobs with `topic`. Free, no token sent. */
    public suspend fun catalogOverview(params: CatalogOverviewParams = CatalogOverviewParams()): CatalogOverview =
        CatalogOverview(
            getObject(
                "/v1/catalog/overview", auth = false,
                query = QueryBuilder()
                    .str("depth", params.depth).str("category", params.category)
                    .str("platform", params.platform).str("topic", params.topic).build(),
            ),
        )

    /** Lists published catalog items. Free, no token sent. */
    public suspend fun publicCatalog(params: PublicCatalogParams = PublicCatalogParams()): PublicCatalogPage =
        PublicCatalogPage(
            getObject(
                "/v1/public-catalog", auth = false,
                query = QueryBuilder()
                    .str("q", params.q).str("text", params.text).str("capability", params.capability)
                    .str("category", params.category).str("provider", params.provider)
                    .str("operationId", params.operationId).int("limit", params.limit)
                    .str("cursor", params.cursor).build(),
            ),
        )

    /** Returns one published item. Free, no token sent. */
    public suspend fun publicCatalogItem(catalogItemId: String): PublicCatalogItem =
        PublicCatalogItem(getObject("/v1/public-catalog/" + percentEncode(catalogItemId), auth = false))

    /** Compares 2 to 20 public items. Free, no token sent. */
    public suspend fun comparePublicCatalog(catalogItemIds: List<String>): CatalogComparison {
        val body = buildJsonObject { put("catalogItemIds", JsonArray(catalogItemIds.map { JsonPrimitive(it) })) }
        return CatalogComparison(
            requestObject(ApiRequest("POST", "/v1/public-catalog/compare", body = body, auth = false)),
        )
    }

    // ---------- catalog, token ----------

    /** Finds endpoints for a task in plain words. Needs `catalog.read`. Free. */
    public suspend fun search(params: SearchParams = SearchParams()): SearchResult =
        SearchResult(
            getObject(
                "/v1/catalog/search", auth = true,
                query = QueryBuilder()
                    .str("q", params.q).int("limit", params.limit).int("offset", params.offset)
                    .str("category", params.category).str("platform", params.platform)
                    .str("provider", params.provider).str("capability", params.capability)
                    .bool("keyless", params.keyless).bool("verified", params.verified)
                    .bool("mock", params.mock).long("maxPriceMicros", params.maxPriceMicros)
                    .str("prefer", params.prefer?.wire).build(),
            ),
        )

    /** Returns up to 5 ranked candidates for a task. Needs `catalog.read`. Free. */
    public suspend fun discover(params: DiscoverParams = DiscoverParams()): DiscoverResult =
        DiscoverResult(
            getObject(
                "/v1/discover", auth = true,
                query = QueryBuilder()
                    .str("query", params.query).str("mode", params.mode)
                    .str("capability", params.capability).str("category", params.category)
                    .str("provider", params.provider).str("prefer", params.prefer?.wire)
                    .int("resultLimit", params.resultLimit).double("maxPrice", params.maxPrice)
                    .bool("includeUnavailable", params.includeUnavailable).build(),
            ),
        )

    /** Lists endpoints page by page. Needs `catalog.read`. Free. */
    public suspend fun catalogEndpoints(
        params: CatalogEndpointsParams = CatalogEndpointsParams(),
    ): CatalogEndpointsPage =
        CatalogEndpointsPage(
            getObject(
                "/v1/catalog/endpoints", auth = true,
                query = QueryBuilder()
                    .str("capability", params.capability).str("category", params.category)
                    .str("platform", params.platform).str("provider", params.provider)
                    .bool("keyless", params.keyless).bool("verified", params.verified)
                    .bool("mock", params.mock).long("maxPriceMicros", params.maxPriceMicros)
                    .bool("includeUnavailable", params.includeUnavailable)
                    .bool("facets", params.facets).int("limit", params.limit)
                    .str("cursor", params.cursor).build(),
            ),
        )

    /** Returns one endpoint's inputs, price and hints. Takes an endpoint id, not `job:<id>`. Free. */
    public suspend fun inspect(endpointId: String): Operation =
        Operation(getObject("/v1/operations/" + percentEncode(endpointId), auth = true))

    // ---------- runs ----------

    /**
     * Runs one endpoint. Paid. Needs `runs.execute`.
     *
     * A run refused before dispatch comes back as a run with status `failed`, not as an
     * exception. An exception means the HTTP call failed (402 `insufficient_balance`, 429, ...).
     * Retries reuse the same idempotency key.
     */
    public suspend fun run(request: RunRequest): Run {
        val key = request.idempotencyKey?.takeIf { it.isNotEmpty() } ?: newIdempotencyKey()
        val body = buildJsonObject {
            put("endpointId", request.endpointId)
            put("input", request.input)
            put("idempotencyKey", key)
            if (request.fallback != null) put("fallback", request.fallback.toJson())
            if (request.output != null) put("output", request.output)
        }
        return Run(
            requestObject(
                ApiRequest(
                    "POST", "/v1/runs",
                    query = QueryBuilder()
                        .str("wait", request.wait?.toString() ?: if (request.waitDefault) "true" else null).build(),
                    body = body, auth = true, idempotencyKey = key,
                ),
            ),
        )
    }

    /**
     * Runs a job such as `people.email.find`; looot picks the provider. Paid.
     *
     * `prefer` goes into `fallback.prefer` and turns fallback on. Without `prefer` and
     * `fallback`, a job run does not fall back. Take job ids from [catalogOverview] or a search
     * row's `capability`, never guess one.
     */
    public suspend fun runJob(request: JobRunRequest): Run {
        var fallback = request.fallback
        if (request.prefer != null) {
            fallback = (fallback ?: Fallback()).copy(prefer = request.prefer)
        }
        return run(
            RunRequest(
                endpointId = "job:" + request.job,
                input = request.input,
                idempotencyKey = request.idempotencyKey,
                fallback = fallback,
                output = request.output,
                wait = request.wait,
                waitDefault = request.waitDefault,
            ),
        )
    }

    /** Returns a run. Needs `runs.read`. */
    public suspend fun getRun(runId: String, params: GetRunParams = GetRunParams()): Run =
        Run(
            getObject(
                "/v1/runs/" + percentEncode(runId), auth = true,
                query = QueryBuilder()
                    .str("fields", params.fields?.joinToString(","))
                    .int("max_items", params.maxItems).build(),
            ),
        )

    /** Returns one page of runs, newest first. Needs `runs.read`. */
    public suspend fun listRuns(params: ListRunsParams = ListRunsParams()): RunList =
        RunList(
            getObject(
                "/v1/runs", auth = true,
                query = QueryBuilder()
                    .str("status", params.status?.value).str("capability", params.capability)
                    .int("limit", params.limit).str("cursor", params.cursor)
                    .bool("includeResult", params.includeResult).build(),
            ),
        )

    /** Follows `nextCursor` until the last page. Stop collecting to stop paging. */
    public fun allRuns(params: ListRunsParams = ListRunsParams()): Flow<RunSummary> = flow {
        var current = params
        while (true) {
            val page = listRuns(current)
            for (run in page.runs) emit(run)
            val next = page.nextCursor
            if (next.isNullOrEmpty()) break
            current = current.copy(cursor = next)
        }
    }

    /**
     * Stops a run and returns it in its current state. A settled run comes back unchanged.
     * Needs `runs.execute`.
     */
    public suspend fun cancelRun(runId: String): Run =
        Run(requestObject(ApiRequest("POST", "/v1/runs/" + percentEncode(runId) + "/cancel", auth = true)))

    /** Lists every provider attempt of a run. Needs `runs.read`. */
    public suspend fun runAttempts(runId: String): RunAttempts =
        RunAttempts(getObject("/v1/runs/" + percentEncode(runId) + "/attempts", auth = true))

    /**
     * Polls [getRun] until the run reaches a terminal status. The first delay is [interval],
     * doubling up to [maxInterval]. Bound the wait with `withTimeout`.
     */
    public suspend fun waitForRun(
        runId: String,
        interval: Duration = 1.seconds,
        maxInterval: Duration = 5.seconds,
    ): Run {
        var wait = interval
        while (true) {
            val run = getRun(runId)
            if (run.isTerminal) return run
            delay(wait)
            wait = minOf(wait * 2, maxInterval)
        }
    }

    // ---------- account ----------

    /** Returns the workspace balance and the top-up link. Needs `usage.read`. Free. */
    public suspend fun balance(): Balance = Balance(getObject("/v1/balance", auth = true))

    /** Names the workspace and role behind the token. Needs `organizations.read`. */
    public suspend fun whoami(): Whoami = Whoami(getObject("/v1/whoami", auth = true))

    /** Lists the workspace's top-ups. Needs `usage.read`. To add credit, show `balance().topUpLink`. */
    public suspend fun listTopUps(): TopUpList = TopUpList(getObject("/v1/top-ups", auth = true))

    /** Returns one page of ledger entries. Needs `usage.read`. */
    public suspend fun ledger(params: LedgerParams = LedgerParams()): LedgerPage =
        LedgerPage(
            getObject(
                "/v1/ledger", auth = true,
                query = QueryBuilder().int("limit", params.limit).str("cursor", params.cursor).build(),
            ),
        )

    /** Asks looot to add a missing provider or job. */
    public suspend fun capabilityRequest(params: CapabilityRequestParams): CapabilityRequestReceipt {
        val body = buildJsonObject {
            put("requestId", params.requestId?.takeIf { it.isNotEmpty() } ?: newIdempotencyKey())
            put("title", params.title)
            put("description", params.description)
            if (params.desiredInputs != null) {
                put("desiredInputs", JsonArray(params.desiredInputs.map { JsonPrimitive(it) }))
            }
            if (params.desiredOutputs != null) {
                put("desiredOutputs", JsonArray(params.desiredOutputs.map { JsonPrimitive(it) }))
            }
            put("idempotencyKey", params.idempotencyKey?.takeIf { it.isNotEmpty() } ?: newIdempotencyKey())
        }
        return CapabilityRequestReceipt(
            requestObject(ApiRequest("POST", "/v1/capability-requests", body = body, auth = true)),
        )
    }

    /**
     * Fetches a run's file from `result.media.downloadPath`. The path must start with a single
     * `/`, so the token never goes to another host.
     */
    public suspend fun downloadMedia(downloadPath: String): Media {
        if (!downloadPath.startsWith("/") || downloadPath.startsWith("//")) {
            throw IllegalArgumentException("looot: download path must start with a single \"/\", got \"$downloadPath\"")
        }
        val path = downloadPath.substringBefore('?')
        val rawQuery = if (downloadPath.contains('?')) downloadPath.substringAfter('?') else ""
        val query = rawQuery.split('&').filter { it.isNotEmpty() }.map {
            val k = it.substringBefore('=')
            val v = if (it.contains('=')) it.substringAfter('=') else ""
            URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
        }
        val response = send(ApiRequest("GET", encodePath(path), query = query, auth = true))
        return Media(response.headers["content-type"], response.body)
    }

    // ---------- plumbing ----------

    private class ApiRequest(
        val method: String,
        val path: String,
        val query: List<Pair<String, String>> = emptyList(),
        val body: JsonObject? = null,
        val auth: Boolean = false,
        val idempotencyKey: String? = null,
    )

    private suspend fun getObject(
        path: String,
        auth: Boolean,
        query: List<Pair<String, String>> = emptyList(),
    ): JsonObject = requestObject(ApiRequest("GET", path, query = query, auth = auth))

    /** Sends the request and decodes the 2xx body as a JSON object. */
    private suspend fun requestObject(request: ApiRequest): JsonObject {
        val response = send(request)
        val text = response.body.toString(Charsets.UTF_8)
        val parsed: JsonElement? = try {
            if (text.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(text)
        } catch (e: Exception) {
            null
        }
        return parsed as? JsonObject ?: throw LoootException(
            status = response.status,
            code = "invalid_response",
            message = "${request.method} ${request.path} returned a body that is not a JSON object",
            requestId = response.headers["x-request-id"],
            body = JsonPrimitive(text),
            method = request.method,
            path = request.path,
        )
    }

    private suspend fun send(request: ApiRequest): TransportResponse {
        if (request.auth && token == null) {
            throw LoootException(
                status = 401,
                code = "missing_token",
                message = "${request.method} ${request.path} needs a token: set LOOOT_TOKEN or pass token",
                method = request.method,
                path = request.path,
            )
        }
        var url = baseUrl + request.path
        if (request.query.isNotEmpty()) url += "?" + encodeQuery(request.query)

        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        headers["User-Agent"] = userAgent
        if (request.body != null) headers["Content-Type"] = "application/json"
        if (request.auth && token != null) headers["Authorization"] = "Bearer $token"
        if (agent != null) headers["X-Looot-Agent"] = agent
        if (request.idempotencyKey != null) headers["Idempotency-Key"] = request.idempotencyKey
        val payload = request.body?.toString()

        var attempt = 0
        while (true) {
            val failure: LoootException = try {
                val response = transport.execute(TransportRequest(request.method, url, headers, payload, timeout))
                if (response.status in 200..299) return response
                errorFromResponse(request, response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpTimeoutException) {
                transportFailure(request, "timeout", "${request.method} ${request.path} timed out", e)
            } catch (e: IOException) {
                transportFailure(
                    request, "network_error",
                    "${request.method} ${request.path} could not reach looot: ${e.message ?: e::class.simpleName}", e,
                )
            }
            if (attempt >= maxRetries || !shouldAutoRetry(failure)) throw failure
            delay(retryDelay(failure, attempt))
            attempt++
        }
    }

    private fun errorFromResponse(request: ApiRequest, response: TransportResponse): LoootException {
        val text = response.body.toString(Charsets.UTF_8)
        val json = try {
            if (text.isBlank()) null else Json.parseToJsonElement(text)
        } catch (e: Exception) {
            null
        }
        return LoootException.fromResponse(request.method, request.path, response.status, response.headers, text, json)
    }

    private fun transportFailure(request: ApiRequest, code: String, message: String, cause: Throwable): LoootException =
        LoootException(
            status = 0, code = code, message = message, retryable = true,
            method = request.method, path = request.path, cause = cause,
        )

    /** Retries are limited to 429, retryable 503s and transport failures. */
    private fun shouldAutoRetry(e: LoootException): Boolean {
        if (!e.retryable) return false
        return when (e.status) {
            429, 503 -> true
            0 -> e.code == "network_error" || e.code == "timeout"
            else -> false
        }
    }

    /** Waits `Retry-After` when sent, else 0.5 s, 1 s, 2 s with jitter. Capped at 30 s. */
    private fun retryDelay(e: LoootException, attempt: Int): Duration {
        val retryAfter = e.retryAfterSeconds
        var seconds = if (retryAfter != null && retryAfter > 0) {
            retryAfter
        } else {
            0.5 * (1 shl attempt) + Random.nextInt(250) / 1000.0
        }
        if (seconds > MAX_RETRY_WAIT_SECONDS) seconds = MAX_RETRY_WAIT_SECONDS
        return (seconds * 1000).toLong().milliseconds
    }

    private fun newIdempotencyKey(): String = "sdk-" + UUID.randomUUID().toString()

    public companion object {
        /** This SDK's version. */
        public const val VERSION: String = "0.1.0"
    }
}
