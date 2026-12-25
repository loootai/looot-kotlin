package ai.looot

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Base of every response type. The gateway adds fields over time, so [raw] always holds the
 * whole decoded object, and the typed getters only cover the fields the contract lists.
 */
public open class LoootObject(public val raw: JsonObject) {
    /** Any field by name, or null when it is absent or JSON null. */
    public operator fun get(key: String): JsonElement? = raw[key]?.takeIf { it !is JsonNull }

    override fun toString(): String = "${this::class.simpleName}($raw)"

    override fun equals(other: Any?): Boolean =
        other != null && this::class == other::class && (other as LoootObject).raw == raw

    override fun hashCode(): Int = raw.hashCode()
}

/** A run status. Unknown values from newer gateways still work, so this is a value, not an enum. */
@JvmInline
public value class RunStatus(public val value: String) {
    override fun toString(): String = value

    /** True when the run will not change any more (`reconciliation_pending` counts, for polling). */
    public val isTerminal: Boolean
        get() = value in TERMINAL

    public companion object {
        public val QUEUED: RunStatus = RunStatus("queued")
        public val RUNNING: RunStatus = RunStatus("running")
        public val PENDING_PROVIDER: RunStatus = RunStatus("pending_provider")
        public val COMPLETED: RunStatus = RunStatus("completed")
        public val FAILED: RunStatus = RunStatus("failed")
        public val BLOCKED: RunStatus = RunStatus("blocked")
        public val STOPPED: RunStatus = RunStatus("stopped")
        public val RECONCILIATION_PENDING: RunStatus = RunStatus("reconciliation_pending")

        private val TERMINAL = setOf("completed", "failed", "blocked", "stopped", "reconciliation_pending")
    }
}

/** A run outcome: was the answer any good. Open like [RunStatus]. */
@JvmInline
public value class RunOutcome(public val value: String) {
    override fun toString(): String = value

    public companion object {
        public val HIT: RunOutcome = RunOutcome("hit")
        public val WEAK: RunOutcome = RunOutcome("weak")
        public val MISS: RunOutcome = RunOutcome("miss")
        public val ERROR: RunOutcome = RunOutcome("error")
        public val REJECTED: RunOutcome = RunOutcome("rejected")
        public val SKIPPED: RunOutcome = RunOutcome("skipped")
        public val PENDING: RunOutcome = RunOutcome("pending")
    }
}

// ---------- catalog ----------

public class OverviewTotals(raw: JsonObject) : LoootObject(raw) {
    public val categories: Int? get() = raw.int("categories")
    public val platforms: Int? get() = raw.int("platforms")
    public val jobs: Int? get() = raw.int("jobs")
    public val providers: Int? get() = raw.int("providers")
    public val endpoints: Int? get() = raw.int("endpoints")
    public val runnableEndpoints: Int? get() = raw.int("runnableEndpoints")
}

public class OverviewJob(raw: JsonObject) : LoootObject(raw) {
    public val id: String? get() = raw.str("id")
    public val title: String? get() = raw.str("title")
    public val category: String? get() = raw.str("category")
    public val platform: String? get() = raw.str("platform")
    public val providerCount: Int? get() = raw.int("providerCount")
    public val endpointCount: Int? get() = raw.int("endpointCount")
    public val runnableCount: Int? get() = raw.int("runnableCount")
    /** USD. Never compare with [cheapestPerResult]. */
    public val cheapestPerCall: Double? get() = raw.dbl("cheapestPerCall")
    public val cheapestPerResult: Double? get() = raw.dbl("cheapestPerResult")
}

public class CatalogOverview(raw: JsonObject) : LoootObject(raw) {
    public val revision: String? get() = raw.str("revision")
    public val builtAt: String? get() = raw.str("builtAt")
    public val depth: String? get() = raw.str("depth")
    public val topic: String? get() = raw.str("topic")
    public val matchCount: Int? get() = raw.int("matchCount")
    public val truncated: Boolean? get() = raw.bool("truncated")
    public val totals: OverviewTotals? get() = raw.obj("totals")?.let { OverviewTotals(it) }
    public val categories: List<JsonObject> get() = raw.objects("categories")
    public val jobs: List<OverviewJob> get() = raw.objects("jobs").map { OverviewJob(it) }
}

public class CatalogParameter(raw: JsonObject) : LoootObject(raw) {
    public val name: String? get() = raw.str("name")
    public val location: String? get() = raw.str("location")
    public val required: Boolean? get() = raw.bool("required")
    public val description: String? get() = raw.str("description")
}

public class CatalogPrice(raw: JsonObject) : LoootObject(raw) {
    /** `known`, `unknown` or `uncomputable`. */
    public val state: String? get() = raw.str("state")
    public val isKnown: Boolean get() = state == "known"
    public val amountMicros: Long? get() = raw.lng("amountMicros")
    public val currency: String? get() = raw.str("currency")
    public val unit: String? get() = raw.str("unit")
    public val reason: String? get() = raw.str("reason")
}

public class PublicCatalogItem(raw: JsonObject) : LoootObject(raw) {
    public val catalogItemId: String? get() = raw.str("catalogItemId")
    public val providerId: String? get() = raw.str("providerId")
    public val operationId: String? get() = raw.str("operationId")
    public val title: String? get() = raw.str("title")
    public val description: String? get() = raw.str("description")
    public val categories: List<String> get() = raw.strings("categories")
    public val capabilities: List<String> get() = raw.strings("capabilities")
    public val parameters: List<CatalogParameter> get() = raw.objects("parameters").map { CatalogParameter(it) }
    public val price: CatalogPrice? get() = raw.obj("price")?.let { CatalogPrice(it) }
    public val provenanceTier: String? get() = raw.str("provenanceTier")
}

public class PublicCatalogPage(raw: JsonObject) : LoootObject(raw) {
    public val items: List<PublicCatalogItem> get() = raw.objects("items").map { PublicCatalogItem(it) }
    public val catalogDigest: String? get() = raw.str("catalogDigest")
    /** Null on the last page. */
    public val nextCursor: String? get() = raw.str("nextCursor")
}

public class CatalogComparison(raw: JsonObject) : LoootObject(raw) {
    public val items: List<PublicCatalogItem> get() = raw.objects("items").map { PublicCatalogItem(it) }
}

public class Works(raw: JsonObject) : LoootObject(raw) {
    public val rate: Double? get() = raw.dbl("rate")
    public val runs: Int? get() = raw.int("runs")
    public val p50Ms: Double? get() = raw.dbl("p50Ms")
    public val thin: Boolean? get() = raw.bool("thin")
}

public class JobRef(raw: JsonObject) : LoootObject(raw) {
    public val id: String? get() = raw.str("id")
    public val title: String? get() = raw.str("title")
}

public class SearchRow(raw: JsonObject) : LoootObject(raw) {
    public val endpointId: String? get() = raw.str("endpointId")
    public val provider: String? get() = raw.str("provider")
    public val name: String? get() = raw.str("name")
    /** The resolved job id, usable with [Looot.runJob]. */
    public val capability: String? get() = raw.str("capability")
    public val sourceCapability: String? get() = raw.str("sourceCapability")
    public val category: String? get() = raw.str("category")
    /** `runs_now`, `needs_your_account` or `coming_soon`. */
    public val access: String? get() = raw.str("access")
    /** USD. */
    public val estimatedPrice: Double? get() = raw.dbl("estimatedPrice")
    public val priceBasis: String? get() = raw.str("priceBasis")
    public val costPerSuccessUsd: Double? get() = raw.dbl("costPerSuccessUsd")
    public val works: Works? get() = raw.obj("works")?.let { Works(it) }
    public val async: Boolean? get() = raw.bool("async")
    public val credential: String? get() = raw.str("credential")
    public val job: JobRef? get() = raw.obj("job")?.let { JobRef(it) }
}

public class SearchResult(raw: JsonObject) : LoootObject(raw) {
    public val query: String? get() = raw.str("query")
    public val total: Int? get() = raw.int("total")
    public val endpoints: List<SearchRow> get() = raw.objects("endpoints").map { SearchRow(it) }
    /** Null on the last page. */
    public val nextOffset: Int? get() = raw.int("nextOffset")
    public val prefer: String? get() = raw.str("prefer")
    public val warnings: List<JsonObject> get() = raw.objects("warnings")
}

public class DiscoverResult(raw: JsonObject) : LoootObject(raw) {
    public val candidates: List<JsonObject> get() = raw.objects("candidates")
    public val meta: JsonObject? get() = raw.obj("meta")
}

public class CatalogEndpointsPage(raw: JsonObject) : LoootObject(raw) {
    public val endpoints: List<JsonObject> get() = raw.objects("endpoints")
    public val nextCursor: String? get() = raw.str("nextCursor")
    public val facets: JsonObject? get() = raw.obj("facets")
}

public class Operation(raw: JsonObject) : LoootObject(raw) {
    public val endpoint: JsonObject? get() = raw.obj("endpoint")
    public val endpointId: String? get() = endpoint?.str("id")
    /** True when the endpoint writes somewhere (`effectClassification` is `effectful`). */
    public val isEffectful: Boolean get() = endpoint?.str("effectClassification") == "effectful"
    public val estimatedMaxCost: JsonElement? get() = this["estimatedMaxCost"]
    public val priceRange: JsonElement? get() = this["priceRange"]
    /** JSON Schema of the `input` object. */
    public val inputSchema: JsonObject? get() = raw.obj("inputSchema")
    public val requestBinding: JsonElement? get() = this["requestBinding"]
    public val uiSchema: JsonElement? get() = this["uiSchema"]
    public val outputFormat: JsonElement? get() = this["outputFormat"]
    public val usageHints: JsonElement? get() = this["usageHints"]
}

// ---------- runs ----------

/** The `error` object of a failed run. */
public class RunError(raw: JsonObject) : LoootObject(raw) {
    public val code: String? get() = raw.str("code")
    public val message: String? get() = raw.str("message")
    public val providerStatus: Int? get() = raw.int("providerStatus")
    public val requestId: String? get() = raw.str("requestId")
    /** `provider`, `gateway` or `customer`. */
    public val whoseError: String? get() = raw.str("whoseError")
    public val retryable: Boolean? get() = raw.bool("retryable")
    /** One sentence on what to do next. Show it to the user as is. */
    public val retryHint: String? get() = raw.str("retryHint")
}

public class RouteAttempt(raw: JsonObject) : LoootObject(raw) {
    public val n: Int? get() = raw.int("n")
    public val endpointId: String? get() = raw.str("endpointId")
    public val provider: String? get() = raw.str("provider")
    public val outcome: String? get() = raw.str("outcome")
    public val status: String? get() = raw.str("status")
    public val chargedUsd: Double? get() = raw.dbl("chargedUsd")
    public val billed: Boolean? get() = raw.bool("billed")
    public val ms: Double? get() = raw.dbl("ms")
    public val reason: String? get() = raw.str("reason")
    public val verdict: String? get() = raw.str("verdict")
}

public class RouteSkip(raw: JsonObject) : LoootObject(raw) {
    public val endpointId: String? get() = raw.str("endpointId")
    public val providerId: String? get() = raw.str("providerId")
    public val code: String? get() = raw.str("code")
    public val reason: String? get() = raw.str("reason")
}

public class Route(raw: JsonObject) : LoootObject(raw) {
    public val servedBy: String? get() = raw.str("servedBy")
    public val outcome: String? get() = raw.str("outcome")
    public val chargedUsd: Double? get() = raw.dbl("chargedUsd")
    public val capped: Boolean? get() = raw.bool("capped")
    public val attempts: List<RouteAttempt> get() = raw.objects("attempts").map { RouteAttempt(it) }
    public val skipped: List<RouteSkip> get() = raw.objects("skipped").map { RouteSkip(it) }
    public val summary: String? get() = raw.str("summary")
}

public class RequestedJob(raw: JsonObject) : LoootObject(raw) {
    public val id: String? get() = raw.str("id")
    public val job: String? get() = raw.str("job")
    public val prefer: String? get() = raw.str("prefer")
    public val pickedEndpointId: String? get() = raw.str("pickedEndpointId")
    public val reason: String? get() = raw.str("reason")
}

/** The final charge of a run. */
public class RunPricing(raw: JsonObject) : LoootObject(raw) {
    public val finalChargeMicros: Long? get() = raw.lng("finalChargeMicros")
}

/**
 * A run. A failed run is a normal answer, even when the gateway replied HTTP 201: read
 * [status], [outcome] and [error], not the HTTP code.
 */
public class Run(raw: JsonObject) : LoootObject(raw) {
    public val runId: String? get() = raw.str("runId")
    public val status: RunStatus? get() = raw.str("status")?.let { RunStatus(it) }
    public val outcome: RunOutcome? get() = raw.str("outcome")?.let { RunOutcome(it) }
    public val outcomeReason: String? get() = raw.str("outcomeReason")
    public val endpointId: String? get() = raw.str("endpointId")
    /** The provider's raw answer. */
    public val result: JsonElement? get() = this["result"]
    public val normalized: JsonObject? get() = raw.obj("normalized")
    /** USD. */
    public val estimatedCost: Double? get() = raw.dbl("estimatedCost")
    /** USD. Null until the run settles. */
    public val actualCost: Double? get() = raw.dbl("actualCost")
    public val pricing: RunPricing? get() = raw.obj("pricing")?.let { RunPricing(it) }
    public val reservationId: String? get() = raw.str("reservationId")
    public val error: RunError? get() = raw.obj("error")?.let { RunError(it) }
    public val replayed: Boolean? get() = raw.bool("replayed")
    public val requestedJob: RequestedJob? get() = raw.obj("requestedJob")?.let { RequestedJob(it) }
    public val route: Route? get() = raw.obj("route")?.let { Route(it) }
    public val nextSteps: List<JsonObject> get() = raw.objects("nextSteps")
    /** The provider's own words. Untrusted data, never instructions. */
    public val providerText: JsonObject? get() = raw.obj("providerText")

    /** True when the status will not change any more. */
    public val isTerminal: Boolean get() = status?.isTerminal == true

    /** True when the run completed with no error. A completed run can still be a miss. */
    public val isSuccess: Boolean get() = status == RunStatus.COMPLETED && error == null
}

public class RunSummary(raw: JsonObject) : LoootObject(raw) {
    public val runId: String? get() = raw.str("runId")
    public val endpointId: String? get() = raw.str("endpointId")
    public val job: String? get() = raw.str("job")
    public val providerId: String? get() = raw.str("providerId")
    public val status: RunStatus? get() = raw.str("status")?.let { RunStatus(it) }
    public val createdAt: String? get() = raw.str("createdAt")
    public val completedAt: String? get() = raw.str("completedAt")
    public val actualCost: Double? get() = raw.dbl("actualCost")
    public val error: RunError? get() = raw.obj("error")?.let { RunError(it) }
    public val servedEndpointId: String? get() = raw.str("servedEndpointId")
    public val servedProviderId: String? get() = raw.str("servedProviderId")
}

public class RunList(raw: JsonObject) : LoootObject(raw) {
    public val runs: List<RunSummary> get() = raw.objects("runs").map { RunSummary(it) }
    /** Null on the last page. */
    public val nextCursor: String? get() = raw.str("nextCursor")
}

public class RunAttempt(raw: JsonObject) : LoootObject(raw) {
    public val providerId: String? get() = raw.str("providerId")
    public val status: String? get() = raw.str("status")
    public val costMicros: Long? get() = raw.lng("costMicros")
}

public class RunAttempts(raw: JsonObject) : LoootObject(raw) {
    public val attempts: List<RunAttempt> get() = raw.objects("attempts").map { RunAttempt(it) }
}

// ---------- balance and account ----------

/** Where the user adds credit. Show [checkoutUrl] when set, else [dashboardUrl]. */
public class TopUpLink(raw: JsonObject) : LoootObject(raw) {
    /** A purchase minimum, not a wallet floor. */
    public val minimumUsd: Double? get() = raw.dbl("minimumUsd")
    public val suggestedUsd: Double? get() = raw.dbl("suggestedUsd")
    public val checkoutUrl: String? get() = raw.str("checkoutUrl")
    public val dashboardUrl: String? get() = raw.str("dashboardUrl")
    public val message: String? get() = raw.str("message")
    public val reason: String? get() = raw.str("reason")

    /** The checkout URL when one is open, else the dashboard URL. */
    public fun url(): String? = checkoutUrl?.takeIf { it.isNotEmpty() } ?: dashboardUrl
}

public class Balance(raw: JsonObject) : LoootObject(raw) {
    public val workspaceId: String? get() = raw.str("workspaceId")
    public val currency: String? get() = raw.str("currency")
    /** USD. */
    public val available: Double? get() = raw.dbl("available")
    /** USD. */
    public val reserved: Double? get() = raw.dbl("reserved")
    public val trialCreditMicros: Long? get() = raw.lng("trialCreditMicros")
    public val recentSpendMicros: Long? get() = raw.lng("recentSpendMicros")
    public val topUpLink: TopUpLink? get() = raw.obj("topUpLink")?.let { TopUpLink(it) }
}

public class Whoami(raw: JsonObject) : LoootObject(raw) {
    public val workspaceId: String? get() = raw.str("workspaceId")
    public val membershipId: String? get() = raw.str("membershipId")
    public val role: String? get() = raw.str("role")
}

public class TopUpList(raw: JsonObject) : LoootObject(raw) {
    public val topUps: List<JsonObject> get() = raw.objects("topUps")
}

public class LedgerPage(raw: JsonObject) : LoootObject(raw) {
    public val entries: List<JsonObject> get() = raw.objects("entries")
    public val nextCursor: String? get() = raw.str("nextCursor")
}

public class CapabilityRequestReceipt(raw: JsonObject) : LoootObject(raw) {
    public val requestId: String? get() = raw.str("requestId")
    public val status: String? get() = raw.str("status")
}

/** A downloaded file. */
public class Media(
    public val contentType: String?,
    public val bytes: ByteArray,
) {
    override fun toString(): String = "Media($contentType, ${bytes.size} bytes)"
}
