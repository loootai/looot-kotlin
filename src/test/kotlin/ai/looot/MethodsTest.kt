package ai.looot

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MethodsTest {
    @Test
    fun publicCatalogRoutesSendNoAuthorization() = runTest {
        val t = FakeTransport { reply(200, """{"items":[{"catalogItemId":"a","price":{"state":"known","amountMicros":143880,"currency":"USD"},"parameters":[{"name":"email","required":true}]}],"nextCursor":"abc"}""") }
        val c = newClient(t)
        val page = c.publicCatalog(PublicCatalogParams(capability = "people_email_verify", limit = 1))
        c.publicCatalogItem("a")
        c.comparePublicCatalog(listOf("a", "b"))
        c.catalogOverview()
        assertEquals("abc", page.nextCursor)
        val item = page.items.single()
        assertEquals(true, item.price?.isKnown)
        assertEquals(143880L, item.price?.amountMicros)
        assertEquals("email", item.parameters.single().name)
        assertEquals(mapOf("capability" to "people_email_verify", "limit" to "1"), t.requests[0].query())
        assertEquals("/v1/public-catalog/compare", t.requests[2].path())
        assertEquals("POST", t.requests[2].method)
        assertEquals(listOf("a", "b"), t.requests[2].jsonBody()["catalogItemIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(t.requests.all { it.header("Authorization") == null })
    }

    @Test
    fun tokenRoutesHitTheirPaths() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        val c = newClient(t)
        c.discover(DiscoverParams(query = "find emails", includeUnavailable = true))
        c.catalogEndpoints(CatalogEndpointsParams(facets = true, limit = 10))
        c.inspect("icypeas-email-verify")
        c.getRun("run_1", GetRunParams(fields = listOf("a.b", "c"), maxItems = 5))
        c.listRuns(ListRunsParams(status = RunStatus.COMPLETED, limit = 5, includeResult = true))
        c.cancelRun("run_1")
        c.runAttempts("run_1")
        c.balance()
        c.whoami()
        c.listTopUps()
        c.ledger(LedgerParams(limit = 3))
        c.capabilityRequest(CapabilityRequestParams(title = "Add X", description = "Need X"))
        val seen = t.requests.map { it.method + " " + it.path() }
        assertEquals(
            listOf(
                "GET /v1/discover", "GET /v1/catalog/endpoints", "GET /v1/operations/icypeas-email-verify",
                "GET /v1/runs/run_1", "GET /v1/runs", "POST /v1/runs/run_1/cancel",
                "GET /v1/runs/run_1/attempts", "GET /v1/balance", "GET /v1/whoami", "GET /v1/top-ups",
                "GET /v1/ledger", "POST /v1/capability-requests",
            ),
            seen,
        )
        assertTrue(t.requests.all { it.header("Authorization") == "Bearer $TEST_TOKEN" })
        assertEquals(mapOf("query" to "find emails", "includeUnavailable" to "true"), t.requests[0].query())
        assertEquals(mapOf("facets" to "true", "limit" to "10"), t.requests[1].query())
        assertEquals(mapOf("fields" to "a.b,c", "max_items" to "5"), t.requests[3].query())
        assertEquals(mapOf("status" to "completed", "limit" to "5", "includeResult" to "true"), t.requests[4].query())
        assertNull(t.requests[5].body)
        assertNull(t.requests[5].header("Content-Type"))
        val cap = t.requests[11].jsonBody()
        assertTrue(cap["requestId"]!!.jsonPrimitive.content.startsWith("sdk-"))
        assertTrue(cap["idempotencyKey"]!!.jsonPrimitive.content.startsWith("sdk-"))
    }

    @Test
    fun getRequestsNeverSendContentType() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).balance()
        assertNull(t.requests.single().header("Content-Type"))
        assertEquals("application/json", t.requests.single().header("Accept"))
    }

    @Test
    fun balanceExposesTopUpLink() = runTest {
        val t = FakeTransport {
            reply(200, """{"currency":"USD","available":0.01,"reserved":0,"topUpLink":{"minimumUsd":5,"checkoutUrl":null,"dashboardUrl":"https://looot.ai/usage?top_up=1"}}""")
        }
        val b = newClient(t).balance()
        assertEquals(0.01, b.available)
        assertEquals(5.0, b.topUpLink?.minimumUsd)
        assertEquals("https://looot.ai/usage?top_up=1", b.topUpLink?.url())
    }

    @Test
    fun allRunsFollowsCursorUntilNull() = runTest {
        val t = FakeTransport { n, _ ->
            if (n == 1) reply(200, """{"runs":[{"runId":"r1"},{"runId":"r2"}],"nextCursor":"c2"}""")
            else reply(200, """{"runs":[{"runId":"r3"}],"nextCursor":null}""")
        }
        val ids = newClient(t).allRuns(ListRunsParams(limit = 2)).toList().map { it.runId }
        assertEquals(listOf("r1", "r2", "r3"), ids)
        assertEquals("c2", t.requests[1].query()["cursor"])
        assertNull(t.requests[0].query()["cursor"])
    }

    @Test
    fun waitForRunPollsUntilTerminal() = runTest {
        val t = FakeTransport { n, _ ->
            reply(200, if (n < 3) """{"runId":"r","status":"running"}""" else """{"runId":"r","status":"completed"}""")
        }
        val run = newClient(t).waitForRun("r")
        assertEquals(RunStatus.COMPLETED, run.status)
        assertEquals(3, t.requests.size)
    }

    @Test
    fun downloadMediaUsesTokenOnGatewayPathOnly() = runTest {
        val t = FakeTransport { TransportResponse(200, mapOf("content-type" to "image/png"), byteArrayOf(1, 2, 3)) }
        val media = newClient(t).downloadMedia("/v1/runs/run_1/media?name=a%20b")
        assertEquals("image/png", media.contentType)
        assertEquals(3, media.bytes.size)
        val req = t.requests.single()
        assertEquals("/v1/runs/run_1/media", req.path())
        assertEquals("a b", req.query()["name"])
        assertEquals("Bearer $TEST_TOKEN", req.header("Authorization"))
        val failure = runCatching { newClient(t).downloadMedia("https://evil.example.com/x") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(1, t.requests.size)
    }

    @Test
    fun downloadMediaEncodesThePathOnce() = runTest {
        val t = FakeTransport { TransportResponse(200, emptyMap(), byteArrayOf(1)) }
        newClient(t).downloadMedia("/v1/media/my file/\u00e9t\u00e9%20a+b%.png")
        assertEquals("https://api.looot.ai/v1/media/my%20file/%C3%A9t%C3%A9%20a+b%25.png", t.requests.single().url)
    }

    @Test
    fun waitDefaultSendsTrueAndANumberWins() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        val c = newClient(t)
        c.run(RunRequest(endpointId = "x", waitDefault = true))
        c.runJob(JobRunRequest(job = "people.email.find", waitDefault = true))
        c.run(RunRequest(endpointId = "x", wait = 5, waitDefault = true))
        c.run(RunRequest(endpointId = "x"))
        assertEquals(listOf("true", "true", "5", null), t.requests.map { it.query()["wait"] })
    }

    @Test
    fun runPricingIsTyped() = runTest {
        val t = FakeTransport { n, _ -> reply(200, if (n == 1) """{"runId":"r","pricing":{"finalChargeMicros":1900}}""" else "{}") }
        val c = newClient(t)
        assertEquals(1900L, c.getRun("r").pricing?.finalChargeMicros)
        assertEquals(null, c.getRun("r").pricing)
    }

    @Test
    fun smallDoublesAreSentAsPlainDecimals() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).discover(DiscoverParams(maxPrice = 0.0001))
        assertEquals("0.0001", t.requests.single().query()["maxPrice"])
    }
}
