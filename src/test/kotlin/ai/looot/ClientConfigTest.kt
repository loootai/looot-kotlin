package ai.looot

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientConfigTest {
    @Test
    fun baseUrlOverrideStripsTrailingSlashes() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t, baseUrl = "http://localhost:8787//").balance()
        assertEquals("http://localhost:8787/v1/balance", t.requests.single().url)
    }

    @Test
    fun defaultBaseUrl() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).balance()
        assertEquals("https://api.looot.ai/v1/balance", t.requests.single().url)
    }

    @Test
    fun tokenFallsBackToEnvironmentTrimmed() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        Looot(transport = t, env = { if (it == "LOOOT_TOKEN") "  from-env  " else null }).balance()
        assertEquals("Bearer from-env", t.requests.single().header("Authorization"))
    }

    @Test
    fun optionBeatsEnvironmentAndEmptyMeansNoToken() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        Looot(token = "opt", transport = t, env = { "from-env" }).balance()
        assertEquals("Bearer opt", t.requests.single().header("Authorization"))
        val e = assertFailsWith<LoootException> { Looot(token = "", transport = t, env = { "from-env" }).balance() }
        assertEquals("missing_token", e.code)
        val blank = assertFailsWith<LoootException> { Looot(transport = t, env = { "   " }).balance() }
        assertEquals("missing_token", blank.code)
        assertEquals(1, t.requests.size)
    }

    @Test
    fun userAgentAndAgentHeaders() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t, agent = "my-app").balance()
        val ua = t.requests.single().header("User-Agent")!!
        assertTrue(Regex("""looot-kotlin/0\.1\.0 kotlin/\d+\.\d+\.\d+ java/\d+$""").containsMatchIn(ua), ua)
        assertEquals("my-app", t.requests.single().header("X-Looot-Agent"))
    }

    @Test
    fun noAgentHeaderUnlessSet() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t).balance()
        assertNull(t.requests.single().header("X-Looot-Agent"))
    }

    @Test
    fun agentNameIsCappedAt64Characters() = runTest {
        val t = FakeTransport { reply(200, "{}") }
        newClient(t, agent = "x".repeat(100)).balance()
        assertEquals(64, t.requests.single().header("X-Looot-Agent")!!.length)
    }

    @Test
    fun tokenNeverAppearsInToStringOrErrors() = runTest {
        val t = FakeTransport { reply(401, errorBody("unauthorized", "bad token")) }
        val c = newClient(t)
        assertFalse(c.toString().contains(TEST_TOKEN))
        val e = assertFailsWith<LoootException> { c.balance() }
        assertFalse(e.toString().contains(TEST_TOKEN))
        assertFalse((e.message ?: "").contains(TEST_TOKEN))
        assertFalse(t.requests.single().toString().contains(TEST_TOKEN))
    }

    @Test
    fun versionConstantsMatchTheBuild() {
        assertEquals("0.1.0", Looot.VERSION)
        assertEquals("https://api.looot.ai", DEFAULT_BASE_URL)
    }
}
