package ai.looot

import kotlinx.coroutines.future.await
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CompletionException
import kotlin.time.Duration
import kotlin.time.toJavaDuration

/** One HTTP request as the client hands it to a [Transport]. */
public class TransportRequest(
    public val method: String,
    public val url: String,
    public val headers: Map<String, String>,
    public val body: String?,
    public val timeout: Duration,
) {
    // Headers can hold the bearer token, so they stay out of toString.
    override fun toString(): String = "TransportRequest($method $url)"
}

/** One HTTP answer. Header names are lowercase. */
public class TransportResponse(
    public val status: Int,
    public val headers: Map<String, String>,
    public val body: ByteArray,
) {
    override fun toString(): String = "TransportResponse($status, ${body.size} bytes)"
}

/**
 * Sends one request and returns the answer for any HTTP status. Throw an [IOException] for a
 * network failure and a [java.net.http.HttpTimeoutException] for a timeout. Tests inject a fake.
 */
public fun interface Transport {
    @Throws(IOException::class)
    public suspend fun execute(request: TransportRequest): TransportResponse
}

/** The default [Transport], built on `java.net.http.HttpClient`. */
public class JavaHttpTransport(
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(15))
        .build(),
) : Transport {
    override suspend fun execute(request: TransportRequest): TransportResponse {
        val builder = HttpRequest.newBuilder(URI.create(request.url))
            .timeout(request.timeout.toJavaDuration())
        for ((name, value) in request.headers) builder.header(name, value)
        val publisher = if (request.body != null) {
            HttpRequest.BodyPublishers.ofString(request.body)
        } else {
            HttpRequest.BodyPublishers.noBody()
        }
        builder.method(request.method, publisher)
        val response = try {
            client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofByteArray()).await()
        } catch (e: CompletionException) {
            throw e.cause ?: e
        }
        val headers = HashMap<String, String>()
        for ((name, values) in response.headers().map()) {
            if (values.isNotEmpty()) headers[name.lowercase()] = values[0]
        }
        return TransportResponse(response.statusCode(), headers, response.body())
    }
}
