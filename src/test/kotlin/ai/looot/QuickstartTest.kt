package ai.looot

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The README quickstart, against a fake transport. */
class QuickstartTest {
    @Test
    fun searchInspectRun() = runTest {
        val t = FakeTransport { n, _ ->
            when (n) {
                1 -> reply(200, """{"endpoints":[{"endpointId":"icypeas-email-verify","capability":"people.email.verify","estimatedPrice":0.0019}]}""")
                2 -> reply(200, """{"endpoint":{"id":"icypeas-email-verify"},"inputSchema":{"type":"object"}}""")
                3 -> reply(200, """{"available":4.5}""")
                else -> reply(200, """{"runId":"run_1","status":"completed","outcome":"hit","result":{"valid":true}}""")
            }
        }
        val looot = newClient(t)
        val row = looot.search(SearchParams(q = "verify an email", prefer = Prefer.CHEAPEST)).endpoints.first()
        val op = looot.inspect(row.endpointId!!)
        val balance = looot.balance()
        val run = looot.runJob(
            JobRunRequest(
                job = row.capability!!,
                input = jsonObjectOf("email" to "jane.doe@example.com"),
                fallback = Fallback.ON,
                wait = 30,
            ),
        )
        assertEquals("icypeas-email-verify", op.endpointId)
        assertEquals(4.5, balance.available)
        assertEquals(RunOutcome.HIT, run.outcome)
        assertEquals(true, run.isSuccess)
    }
}
