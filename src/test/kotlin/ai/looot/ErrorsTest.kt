package ai.looot

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.http.HttpTimeoutException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ErrorsTest {
    @Test
    fun errorFieldsFromEnvelope() = runTest {
        val t = FakeTransport {
            reply(
                429, errorBody("run_rate_limited", "Slow down", "req_9", ",\"retryAfterSeconds\":4"),
                mapOf("retry-after" to "9"),
            )
        }
        val e = assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }
        assertEquals(429, e.status)
        assertEquals("run_rate_limited", e.code)
        assertEquals("Slow down", e.message)
        assertEquals("req_9", e.requestId)
        assertTrue(e.retryable)
        assertEquals(4.0, e.retryAfterSeconds)
        assertTrue(e.body.toString().contains("run_rate_limited"))
    }

    @Test
    fun errorFallbacksWhenBodyIsNotAnEnvelope() = runTest {
        val t = FakeTransport { reply(502, "<html>bad gateway</html>", mapOf("x-request-id" to "hdr_1", "retry-after" to "3")) }
        val e = assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }
        assertEquals("http_502", e.code)
        assertEquals("GET /v1/balance failed with HTTP 502", e.message)
        assertEquals("hdr_1", e.requestId)
        assertEquals(3.0, e.retryAfterSeconds)
        assertFalse(e.retryable)
        assertEquals("<html>bad gateway</html>", e.body?.jsonPrimitive?.content)
    }

    @Test
    fun retryAfterCanBeAnHttpDate() = runTest {
        suspend fun retryAfter(value: String): Double? {
            val t = FakeTransport { reply(429, errorBody("run_rate_limited"), mapOf("retry-after" to value)) }
            return assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }.retryAfterSeconds
        }
        val later = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(20)
        val seconds = retryAfter(DateTimeFormatter.RFC_1123_DATE_TIME.format(later))!!
        assertTrue(seconds > 10 && seconds <= 20, "got $seconds")
        assertNull(retryAfter("Wed, 21 Oct 2015 07:28:00 GMT"))
        assertNull(retryAfter("soon"))
    }

    @Test
    fun retryableTableFollowsTheContract() = runTest {
        suspend fun retryableFor(status: Int, code: String): Boolean {
            val t = FakeTransport { reply(status, errorBody(code)) }
            return assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }.retryable
        }
        assertTrue(retryableFor(429, "too_many_inflight_runs"))
        assertTrue(retryableFor(500, "internal_error"))
        assertTrue(retryableFor(503, "storage_busy"))
        assertFalse(retryableFor(503, "billing_unavailable"))
        assertFalse(retryableFor(400, "validation_error"))
        assertFalse(retryableFor(402, "insufficient_balance"))
        assertFalse(retryableFor(409, "idempotency_conflict"))
        assertFalse(retryableFor(404, "not_found"))
    }

    @Test
    fun bodyRetryableWins() = runTest {
        val t = FakeTransport { reply(400, "{\"error\":{\"code\":\"validation_error\",\"message\":\"m\",\"retryable\":true}}") }
        val e = assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }
        assertTrue(e.retryable)
    }

    @Test
    fun retriesA503WithTheSameIdempotencyKey() = runTest {
        val t = FakeTransport { n, _ ->
            if (n == 1) reply(503, errorBody("storage_busy"), mapOf("retry-after" to "1"))
            else reply(200, """{"runId":"run_1","status":"completed"}""")
        }
        val run = newClient(t).run(RunRequest(endpointId = "x"))
        assertEquals("run_1", run.runId)
        assertEquals(2, t.requests.size)
        val keys = t.requests.map { it.jsonBody()["idempotencyKey"]!!.jsonPrimitive.content }
        assertEquals(keys[0], keys[1])
        assertEquals(keys[0], t.requests[1].header("Idempotency-Key"))
        assertTrue(keys[0].startsWith("sdk-"))
    }

    @Test
    fun retries429ThenGivesUpAfterTwoRetries() = runTest {
        val t = FakeTransport { reply(429, errorBody("rate_limit_exceeded")) }
        val e = assertFailsWith<LoootException> { newClient(t).balance() }
        assertEquals(429, e.status)
        assertEquals(3, t.requests.size)
    }

    @Test
    fun maxRetriesZeroTurnsRetriesOff() = runTest {
        val t = FakeTransport { reply(503, errorBody("catalog_loading")) }
        assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }
        assertEquals(1, t.requests.size)
    }

    @Test
    fun doesNotRetryNonRetryableErrors() = runTest {
        for ((status, code) in listOf(
            400 to "validation_error", 401 to "unauthorized", 402 to "insufficient_balance",
            403 to "forbidden", 404 to "not_found", 409 to "idempotency_conflict", 422 to "rows_mode_unsupported",
            500 to "internal_error", 503 to "billing_unavailable",
        )) {
            val t = FakeTransport { reply(status, errorBody(code)) }
            val e = assertFailsWith<LoootException> { newClient(t).run(RunRequest(endpointId = "x")) }
            assertEquals(code, e.code)
            assertEquals(1, t.requests.size, "$status $code was retried")
        }
    }

    @Test
    fun networkFailureBecomesStatusZeroAndRetries() = runTest {
        val t = FakeTransport { n, _ -> if (n == 1) throw IOException("connection reset") else reply(200, "{}") }
        newClient(t).balance()
        assertEquals(2, t.requests.size)

        val down = FakeTransport { throw IOException("no route") }
        val e = assertFailsWith<LoootException> { newClient(down).balance() }
        assertEquals(0, e.status)
        assertEquals("network_error", e.code)
        assertTrue(e.retryable)
        assertEquals(3, down.requests.size)
    }

    @Test
    fun timeoutBecomesTimeoutCode() = runTest {
        val t = FakeTransport { throw HttpTimeoutException("request timed out") }
        val e = assertFailsWith<LoootException> { newClient(t, maxRetries = 0).balance() }
        assertEquals(0, e.status)
        assertEquals("timeout", e.code)
        assertTrue(e.retryable)
    }

    @Test
    fun nonJsonSuccessBodyIsInvalidResponse() = runTest {
        val t = FakeTransport { reply(200, "not json") }
        val e = assertFailsWith<LoootException> { newClient(t).balance() }
        assertEquals("invalid_response", e.code)
    }
}
