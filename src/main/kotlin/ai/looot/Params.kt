package ai.looot

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Provider ranking for search and fallback. */
public enum class Prefer(public val wire: String) {
    CHEAPEST("cheapest"),
    RELIABLE("reliable"),
    FASTEST("fastest"),
    BALANCED("balanced"),
}

/**
 * Fallback options for a run. Every field is optional. `Fallback()` with nothing set sends
 * `"fallback": true`, which turns fallback on with the gateway's defaults.
 */
public data class Fallback(
    /** False turns fallback off. */
    val enabled: Boolean? = null,
    /** Providers tried, 1 to 10. Default 3. */
    val maxAttempts: Int? = null,
    /** Cap for the whole route in USD, above 0 and at most 100. */
    val maxCostUsd: Double? = null,
    val prefer: Prefer? = null,
    /** Up to 50 endpoint or provider ids to skip. */
    val exclude: List<String>? = null,
    val stopAtFirstMiss: Boolean? = null,
) {
    internal fun isBare(): Boolean = enabled == null && maxAttempts == null && maxCostUsd == null &&
        prefer == null && exclude == null && stopAtFirstMiss == null

    internal fun toJson(): JsonElement {
        if (isBare()) return JsonPrimitive(true)
        return buildJsonObject {
            if (enabled != null) put("enabled", enabled)
            if (maxAttempts != null) put("maxAttempts", maxAttempts)
            if (maxCostUsd != null) put("maxCostUsd", maxCostUsd)
            if (prefer != null) put("prefer", prefer.wire)
            if (exclude != null) put("exclude", JsonArray(exclude.map { JsonPrimitive(it) }))
            if (stopAtFirstMiss != null) put("stopAtFirstMiss", stopAtFirstMiss)
        }
    }

    public companion object {
        /** Fallback on, gateway defaults. */
        public val ON: Fallback = Fallback()
    }
}

/** Run one catalog endpoint. Paid. */
public data class RunRequest(
    /** A catalog endpoint id. For a job use [Looot.runJob]. */
    val endpointId: String,
    val input: JsonObject = JsonObject(emptyMap()),
    /** Build your own from your record (`lead-4821-email`). Generated as `sdk-<uuid>` when null. */
    val idempotencyKey: String? = null,
    val fallback: Fallback? = null,
    val output: JsonObject? = null,
    /** Seconds to wait for the answer, 0 to 60. Sent as a query parameter. */
    val wait: Int? = null,
    /** Waits the gateway's default window (20 s) by sending `wait=true`. Ignored when [wait] is set. */
    val waitDefault: Boolean = false,
)

/** Run a job such as `people.email.find`. looot picks the provider. Paid. */
public data class JobRunRequest(
    val job: String,
    val input: JsonObject = JsonObject(emptyMap()),
    val idempotencyKey: String? = null,
    /** Goes into `fallback.prefer` and turns fallback on. */
    val prefer: Prefer? = null,
    val fallback: Fallback? = null,
    val output: JsonObject? = null,
    val wait: Int? = null,
    /** Waits the gateway's default window (20 s) by sending `wait=true`. Ignored when [wait] is set. */
    val waitDefault: Boolean = false,
)

public data class CatalogOverviewParams(
    /** `summary` (default), `platforms`, `jobs` or `full`. */
    val depth: String? = null,
    val category: String? = null,
    val platform: String? = null,
    val topic: String? = null,
)

public data class PublicCatalogParams(
    val q: String? = null,
    val text: String? = null,
    /** Job id with dots turned into underscores: `people_email_verify`. */
    val capability: String? = null,
    val category: String? = null,
    val provider: String? = null,
    val operationId: String? = null,
    /** 1 to 100. */
    val limit: Int? = null,
    val cursor: String? = null,
)

public data class SearchParams(
    val q: String? = null,
    /** 1 to 200. */
    val limit: Int? = null,
    val offset: Int? = null,
    val category: String? = null,
    val platform: String? = null,
    val provider: String? = null,
    /** Job id with dots: `people.email.find`. */
    val capability: String? = null,
    val keyless: Boolean? = null,
    val verified: Boolean? = null,
    val mock: Boolean? = null,
    val maxPriceMicros: Long? = null,
    val prefer: Prefer? = null,
)

public data class DiscoverParams(
    val query: String? = null,
    val mode: String? = null,
    val capability: String? = null,
    val category: String? = null,
    val provider: String? = null,
    val prefer: Prefer? = null,
    val resultLimit: Int? = null,
    val maxPrice: Double? = null,
    val includeUnavailable: Boolean? = null,
)

public data class CatalogEndpointsParams(
    val capability: String? = null,
    val category: String? = null,
    val platform: String? = null,
    val provider: String? = null,
    val keyless: Boolean? = null,
    val verified: Boolean? = null,
    val mock: Boolean? = null,
    val maxPriceMicros: Long? = null,
    val includeUnavailable: Boolean? = null,
    /** Adds counts. */
    val facets: Boolean? = null,
    /** 1 to 5000. */
    val limit: Int? = null,
    val cursor: String? = null,
)

public data class GetRunParams(
    /** Dotted paths of `result` to keep. */
    val fields: List<String>? = null,
    /** Caps every list, 1 to 10000. */
    val maxItems: Int? = null,
)

public data class ListRunsParams(
    val status: RunStatus? = null,
    val capability: String? = null,
    /** 1 to 50. */
    val limit: Int? = null,
    val cursor: String? = null,
    val includeResult: Boolean? = null,
)

public data class LedgerParams(
    /** 1 to 50. */
    val limit: Int? = null,
    val cursor: String? = null,
)

public data class CapabilityRequestParams(
    val title: String,
    val description: String,
    val desiredInputs: List<String>? = null,
    val desiredOutputs: List<String>? = null,
    /** Generated when null. */
    val requestId: String? = null,
    /** Generated when null. */
    val idempotencyKey: String? = null,
)

/** Builds a [JsonObject] from plain Kotlin values: null, Boolean, Number, String, List, Map and JsonElement. */
public fun jsonObjectOf(vararg entries: Pair<String, Any?>): JsonObject =
    JsonObject(entries.associate { (k, v) -> k to toJsonElement(v) })

private fun toJsonElement(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is String -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJsonElement(v) })
    is Iterable<*> -> JsonArray(value.map { toJsonElement(it) })
    else -> JsonPrimitive(value.toString())
}
