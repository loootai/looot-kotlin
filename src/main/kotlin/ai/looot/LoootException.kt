package ai.looot

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Thrown for every non-2xx answer, a missing token, a network failure and a timeout
 * (status 0). A run that failed is not an exception: [Looot.run] returns it with status
 * `failed`.
 *
 * The token never appears in the message or in [toString].
 */
public class LoootException(
    /** HTTP status, or 0 for a network failure or timeout. */
    public val status: Int,
    /** `error.code` from the body, else `http_<status>`. Local codes: `missing_token`, `network_error`, `timeout`, `invalid_response`. */
    public val code: String,
    message: String,
    /** `error.requestId`, else the `x-request-id` header. */
    public val requestId: String? = null,
    /** True when the same request may succeed later, with the same idempotency key. */
    public val retryable: Boolean = false,
    /** The gateway's one-sentence advice, when it sends one. */
    public val retryHint: String? = null,
    /** Body `retryAfterSeconds`, else the `retry-after` header. */
    public val retryAfterSeconds: Double? = null,
    /** Set on a 402 `insufficient_balance`: where the user can add credit. */
    public val topUp: TopUpLink? = null,
    /** The decoded body, or the raw text as a JSON string when it is not JSON. */
    public val body: JsonElement? = null,
    public val method: String? = null,
    public val path: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause) {
    override fun toString(): String {
        val sb = StringBuilder("LoootException(")
        sb.append(code)
        if (status != 0) sb.append(", HTTP ").append(status)
        if (requestId != null) sb.append(", request ").append(requestId)
        sb.append("): ").append(message)
        return sb.toString()
    }

    internal companion object {
        /** The contract's retry table, used when the body does not say. */
        fun retryableByStatus(status: Int, code: String): Boolean = when (status) {
            429, 500 -> true
            503 -> code != "billing_unavailable"
            else -> false
        }

        fun fromResponse(
            method: String,
            path: String,
            status: Int,
            headers: Map<String, String>,
            text: String,
            json: JsonElement?,
        ): LoootException {
            var code = "http_$status"
            var message = "$method $path failed with HTTP $status"
            var requestId: String? = headers["x-request-id"]?.takeIf { it.isNotEmpty() }
            var retryable: Boolean? = null
            var retryHint: String? = null
            var retryAfter: Double? = null
            var topUp: TopUpLink? = null

            val body = json as? JsonObject
            if (body != null) {
                val env = body.obj("error")
                if (env != null) {
                    env.str("code")?.takeIf { it.isNotEmpty() }?.let { code = it }
                    env.str("message")?.takeIf { it.isNotEmpty() }?.let { message = it }
                    env.str("requestId")?.takeIf { it.isNotEmpty() }?.let { requestId = it }
                    env.bool("retryable")?.let { retryable = it }
                    env.str("retryHint")?.let { retryHint = it }
                    env.dbl("retryAfterSeconds")?.takeIf { it > 0 }?.let { retryAfter = it }
                }
                body.dbl("retryAfterSeconds")?.takeIf { it > 0 }?.let { retryAfter = it }
                if (retryHint == null) retryHint = body.str("retryHint")
                body.obj("topUp")?.let { topUp = TopUpLink(it) }
            }
            if (retryAfter == null) retryAfter = parseRetryAfter(headers["retry-after"])

            return LoootException(
                status = status,
                code = code,
                message = message,
                requestId = requestId,
                retryable = retryable ?: retryableByStatus(status, code),
                retryHint = retryHint,
                retryAfterSeconds = retryAfter,
                topUp = topUp,
                body = json ?: if (text.isNotEmpty()) kotlinx.serialization.json.JsonPrimitive(text) else null,
                method = method,
                path = path,
            )
        }

        private fun parseRetryAfter(value: String?): Double? {
            val v = value?.trim().orEmpty()
            if (v.isEmpty()) return null
            val n = v.toDoubleOrNull() ?: secondsUntil(v)
            return if (n != null && n > 0) n else null
        }

        /** `Retry-After` can also be an HTTP-date, such as `Wed, 21 Oct 2026 07:28:00 GMT`. */
        private fun secondsUntil(httpDate: String): Double? = try {
            val at = ZonedDateTime.parse(httpDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            Duration.between(Instant.now(), at).toMillis() / 1000.0
        } catch (e: DateTimeParseException) {
            null
        }
    }
}
