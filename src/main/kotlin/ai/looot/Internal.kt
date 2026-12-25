package ai.looot

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal fun JsonObject.str(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p is JsonNull) null else p.content
}

internal fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

internal fun JsonObject.lng(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

internal fun JsonObject.int(key: String): Int? = lng(key)?.toInt()

internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.elem(key: String): JsonElement? = this[key]?.takeIf { it !is JsonNull }

internal fun JsonObject.objects(key: String): List<JsonObject> =
    arr(key)?.mapNotNull { it as? JsonObject } ?: emptyList()

internal fun JsonObject.strings(key: String): List<String> =
    arr(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content } ?: emptyList()

private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

/** Percent-encodes [s] as UTF-8 so that only unreserved characters stay as they are. */
internal fun percentEncode(s: String): String {
    val sb = StringBuilder()
    for (b in s.toByteArray(Charsets.UTF_8)) {
        val c = (b.toInt() and 0xff).toChar()
        if (UNRESERVED.indexOf(c) >= 0) {
            sb.append(c)
        } else {
            sb.append('%')
            sb.append("0123456789ABCDEF"[(b.toInt() shr 4) and 0xf])
            sb.append("0123456789ABCDEF"[b.toInt() and 0xf])
        }
    }
    return sb.toString()
}

/** Characters RFC 3986 allows in a path besides the unreserved ones. */
private const val PATH_SAFE = "/!$&'()*+,;=:@"

private fun isHex(b: Byte): Boolean = b.toInt().toChar().let { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }

/** Percent-encodes what a URL path cannot hold (spaces, non-ASCII, ...). Existing `%XX` escapes stay as they are. */
internal fun encodePath(path: String): String {
    val bytes = path.toByteArray(Charsets.UTF_8)
    val sb = StringBuilder()
    for ((i, b) in bytes.withIndex()) {
        val c = (b.toInt() and 0xff).toChar()
        val escape = c == '%' && i + 2 < bytes.size && isHex(bytes[i + 1]) && isHex(bytes[i + 2])
        if (escape || UNRESERVED.indexOf(c) >= 0 || PATH_SAFE.indexOf(c) >= 0) {
            sb.append(c)
        } else {
            sb.append('%')
            sb.append("0123456789ABCDEF"[(b.toInt() shr 4) and 0xf])
            sb.append("0123456789ABCDEF"[b.toInt() and 0xf])
        }
    }
    return sb.toString()
}

/** Builds a query string that never carries a null or empty value. */
internal class QueryBuilder {
    private val pairs = mutableListOf<Pair<String, String>>()

    fun str(key: String, value: String?): QueryBuilder {
        if (!value.isNullOrEmpty()) pairs.add(key to value)
        return this
    }

    fun int(key: String, value: Int?): QueryBuilder {
        if (value != null) pairs.add(key to value.toString())
        return this
    }

    fun long(key: String, value: Long?): QueryBuilder {
        if (value != null) pairs.add(key to value.toString())
        return this
    }

    fun double(key: String, value: Double?): QueryBuilder {
        if (value != null) pairs.add(key to java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString())
        return this
    }

    fun bool(key: String, value: Boolean?): QueryBuilder {
        if (value != null) pairs.add(key to if (value) "true" else "false")
        return this
    }

    fun build(): List<Pair<String, String>> = pairs.toList()
}

internal fun encodeQuery(pairs: List<Pair<String, String>>): String =
    pairs.joinToString("&") { (k, v) -> percentEncode(k) + "=" + percentEncode(v) }
