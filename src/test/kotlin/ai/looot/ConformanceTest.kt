package ai.looot

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConformanceTest {
    @Test
    fun catalogOverviewSendsTopicAndNoAuthorization() = runTest {
        val t = FakeTransport { reply(200, """{"revision":"1","topic":"email","matchCount":2,"jobs":[{"id":"people.email.find","cheapestPerCall":0.0036}]}""") }
        val overview = newClient(t).catalogOverview(CatalogOverviewParams(topic = "email"))
        val req = t.requests.single()
        assertEquals("GET", req.method)
        assertEquals("/v1/catalog/overview", req.path())
        assertEquals("email", req.query()["topic"])
        assertNull(req.header("Authorization"))
        assertEquals("people.email.find", overview.jobs.single().id)
        assertEquals(0.0036, overview.jobs.single().cheapestPerCall)
    }

    @Test
    fun searchSendsBearerMapsParamsAndDropsUnset() = runTest {
        val t = FakeTransport { reply(200, """{"query":"verify an email","total":1,"nextOffset":null,"endpoints":[{"endpointId":"icypeas-email-verify","estimatedPrice":0.0019}]}""") }
        val result = newClient(t).search(
            SearchParams(q = "verify an email", prefer = Prefer.CHEAPEST, maxPriceMicros = 5000, keyless = true),
        )
        val req = t.requests.single()
        assertEquals("/v1/catalog/search", req.path())
        assertEquals("Bearer $TEST_TOKEN", req.header("Authorization"))
        assertEquals(
            mapOf("q" to "verify an email", "prefer" to "cheapest", "maxPriceMicros" to "5000", "keyless" to "true"),
            req.query(),
        )
        assertEquals("icypeas-email-verify", result.endpoints.single().endpointId)
        assertNull(result.nextOffset)
    }

    @Test
    fun falseBooleanIsSentLowercase() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).search(SearchParams(verified = false))
        assertEquals("false", t.requests.single().query()["verified"])
    }

    @Test
    fun tokenRouteWithoutTokenRaisesMissingTokenAndSendsNothing() = runTest {
        val t = FakeTransport { reply(200) }
        val e = assertFailsWith<LoootException> { newClient(t, token = null).balance() }
        assertEquals(401, e.status)
        assertEquals("missing_token", e.code)
        assertEquals("GET /v1/balance needs a token: set LOOOT_TOKEN or pass token", e.message)
        assertTrue(t.requests.isEmpty())
    }

    @Test
    fun runJobPostsJobIdPutsWaitInQueryAndMergesPrefer() = runTest {
        val t = FakeTransport { reply(200, """{"runId":"run_1","status":"completed","outcome":"hit"}""") }
        val run = newClient(t).runJob(
            JobRunRequest(
                job = "people.email.verify",
                input = jsonObjectOf("email" to "jane.doe@example.com"),
                prefer = Prefer.CHEAPEST,
                fallback = Fallback(maxAttempts = 2),
                wait = 20,
            ),
        )
        val req = t.requests.single()
        assertEquals("POST", req.method)
        assertEquals("/v1/runs", req.path())
        assertEquals("20", req.query()["wait"])
        val body = req.jsonBody()
        assertEquals("job:people.email.verify", body["endpointId"]!!.jsonPrimitive.content)
        assertEquals("cheapest", body["fallback"]!!.jsonObject["prefer"]!!.jsonPrimitive.content)
        assertEquals(2, body["fallback"]!!.jsonObject["maxAttempts"]!!.jsonPrimitive.content.toInt())
        assertFalse(body.containsKey("wait"))
        assertEquals(RunStatus.COMPLETED, run.status)
        assertEquals(RunOutcome.HIT, run.outcome)
    }

    @Test
    fun runJobWithOnlyPreferSendsPreferObject() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).runJob(JobRunRequest(job = "people.email.find", prefer = Prefer.FASTEST))
        assertEquals("""{"prefer":"fastest"}""", t.requests.single().jsonBody()["fallback"].toString())
    }

    @Test
    fun runJobWithoutPreferOrFallbackSendsNoFallbackKey() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).runJob(JobRunRequest(job = "people.email.find"))
        assertFalse(t.requests.single().jsonBody().containsKey("fallback"))
    }

    @Test
    fun bareFallbackSendsTrue() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).runJob(JobRunRequest(job = "company.enrich", fallback = Fallback.ON))
        assertEquals(JsonPrimitive(true), t.requests.single().jsonBody()["fallback"])
    }

    @Test
    fun runKeepsExplicitFallbackAndGeneratesSdkKey() = runTest {
        val t = FakeTransport { reply(200, """{"runId":"run_1","status":"queued"}""") }
        newClient(t).run(
            RunRequest(
                endpointId = "icypeas-email-verify",
                input = jsonObjectOf("email" to "jane.doe@example.com"),
                fallback = Fallback(maxAttempts = 2, maxCostUsd = 0.05),
            ),
        )
        val req = t.requests.single()
        val body = req.jsonBody()
        val key = body["idempotencyKey"]!!.jsonPrimitive.content
        assertTrue(key.startsWith("sdk-") && key.length > 20)
        assertEquals(key, req.header("Idempotency-Key"))
        val fb = body["fallback"]!!.jsonObject
        assertEquals(2, fb["maxAttempts"]!!.jsonPrimitive.content.toInt())
        assertEquals(0.05, fb["maxCostUsd"]!!.jsonPrimitive.content.toDouble())
        assertEquals("application/json", req.header("Content-Type"))
    }

    @Test
    fun callerIdempotencyKeyIsKept() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).run(RunRequest(endpointId = "x", idempotencyKey = "lead-4821-email"))
        val req = t.requests.single()
        assertEquals("lead-4821-email", req.jsonBody()["idempotencyKey"]!!.jsonPrimitive.content)
        assertEquals("lead-4821-email", req.header("Idempotency-Key"))
    }

    @Test
    fun http402BecomesLoootExceptionWithTopUp() = runTest {
        val body = errorBody(
            "insufficient_balance", "Add credit", "req_1",
            ""","topUp":{"checkoutUrl":"https://pay.example.com/c","dashboardUrl":"https://looot.ai/usage?top_up=1"}""",
        )
        val t = FakeTransport { reply(402, body) }
        val e = assertFailsWith<LoootException> { newClient(t).run(RunRequest(endpointId = "x")) }
        assertEquals(402, e.status)
        assertEquals("insufficient_balance", e.code)
        assertEquals("req_1", e.requestId)
        assertFalse(e.retryable)
        assertEquals("https://pay.example.com/c", e.topUp?.url())
        assertEquals(1, t.requests.size)
    }

    @Test
    fun created201FailedRunIsReturnedNotThrown() = runTest {
        val t = FakeTransport {
            reply(201, """{"runId":"run_2","status":"failed","error":{"code":"validation_error","message":"needs input","retryable":false,"whoseError":"customer","retryHint":"Add a domain."}}""")
        }
        val run = newClient(t).runJob(JobRunRequest(job = "company.enrich"))
        assertEquals(RunStatus.FAILED, run.status)
        assertFalse(run.isSuccess)
        assertEquals("validation_error", run.error?.code)
        assertEquals("Add a domain.", run.error?.retryHint)
        assertEquals("customer", run.error?.whoseError)
    }

    @Test
    fun pathSegmentsAreEncodedAsOneSegment() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        val c = newClient(t)
        c.getRun("a/b")
        c.inspect("job:people.email.find")
        c.publicCatalogItem("x y?z")
        c.cancelRun("r/1")
        c.runAttempts("r#1")
        assertEquals("/v1/runs/a%2Fb", t.requests[0].path())
        assertEquals("/v1/operations/job%3Apeople.email.find", t.requests[1].path())
        assertEquals("/v1/public-catalog/x%20y%3Fz", t.requests[2].path())
        assertEquals("/v1/runs/r%2F1/cancel", t.requests[3].path())
        assertEquals("/v1/runs/r%231/attempts", t.requests[4].path())
    }

    @Test
    fun unknownKeysAreKept() = runTest {
        val t = FakeTransport { reply(200, """{"runId":"run_1","status":"shiny_new_status","brandNew":{"a":1}}""") }
        val run = newClient(t).getRun("run_1")
        assertEquals("shiny_new_status", run.status?.value)
        assertFalse(run.isTerminal)
        assertNotNull(run["brandNew"])
        assertEquals(1, run["brandNew"]!!.jsonObject["a"]!!.jsonPrimitive.content.toInt())
        assertTrue(run.raw.containsKey("brandNew"))
    }
}
