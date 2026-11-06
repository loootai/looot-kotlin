package ai.looot

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.net.URLDecoder

const val TEST_TOKEN = "test-token-value"

/** Records every request and answers from [responder]. No network. */
class FakeTransport(private val responder: (Int, TransportRequest) -> TransportResponse) : Transport {
    val requests = mutableListOf<TransportRequest>()

    constructor(single: (TransportRequest) -> TransportResponse) : this({ _, r -> single(r) })

    override suspend fun execute(request: TransportRequest): TransportResponse {
        requests.add(request)
        return responder(requests.size, request)
    }
}

fun reply(status: Int, body: String = "{}", headers: Map<String, String> = emptyMap()): TransportResponse =
    TransportResponse(status, headers, body.toByteArray(Charsets.UTF_8))

fun errorBody(code: String, message: String = "boom", requestId: String? = "req_1", extra: String = ""): String {
    val rid = if (requestId != null) ",\"requestId\":\"" + requestId + "\"" else ""
    return "{\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\"" + rid + "}" + extra + "}"
}

fun newClient(
    transport: Transport,
    token: String? = TEST_TOKEN,
    maxRetries: Int = 2,
    agent: String? = null,
    baseUrl: String = DEFAULT_BASE_URL,
): Looot = Looot(
    token = token, baseUrl = baseUrl, maxRetries = maxRetries, agent = agent,
    transport = transport, env = { null },
)

fun TransportRequest.path(): String = URI(url).rawPath

fun TransportRequest.query(): Map<String, String> {
    val raw = URI(url).rawQuery ?: return emptyMap()
    return raw.split('&').associate {
        URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to
            URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8)
    }
}

fun TransportRequest.jsonBody(): JsonObject = Json.parseToJsonElement(body!!).jsonObject

fun TransportRequest.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
