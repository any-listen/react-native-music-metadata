package com.musicmetadata

import org.json.JSONObject

internal const val DEFAULT_REMOTE_TIMEOUT_MS = 15_000
internal const val DEFAULT_REMOTE_MAX_FETCH_BYTES = 64L * 1024 * 1024

private const val MAX_REMOTE_TIMEOUT_MS = 120_000
private const val MAX_REMOTE_MAX_FETCH_BYTES = 512L * 1024 * 1024
private const val MAX_REMOTE_MIME_TYPE_LENGTH = 256
private const val REMOTE_HEADER_COUNT_LIMIT = 64
private const val REMOTE_HEADER_NAME_LIMIT = 256
private const val REMOTE_HEADER_VALUE_LIMIT = 4096

private val FORBIDDEN_HEADERS = setOf(
  "host",
  "connection",
  "keep-alive",
  "proxy-connection",
  "content-length",
  "transfer-encoding",
  "te",
  "trailer",
  "upgrade",
)

internal data class RemoteReadOptions(
  val skipCovers: Boolean,
  val mimeType: String?,
  val headers: Map<String, String>,
  val timeoutMs: Int,
  val maxFetchBytes: Long,
  val fallbackToFullDownload: Boolean,
) {
  companion object {
    fun parse(json: String): RemoteReadOptions {
      val root = try {
        JSONObject(json)
      } catch(error: Exception) {
        throw IllegalArgumentException("Invalid remote metadata options.", error)
      }
      val skipCovers = optBoolean(root, "skipCovers", false)
      val fallbackToFullDownload = optBoolean(root, "fallbackToFullDownload", false)
      val mimeType = optString(root, "mimeType")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.also {
          require(it.length <= MAX_REMOTE_MIME_TYPE_LENGTH) { "mimeType is too long." }
        }
      val headers = parseHeaders(root.opt("headers"))
      val timeoutMs = optInteger(
        root,
        "timeoutMs",
        DEFAULT_REMOTE_TIMEOUT_MS,
        MAX_REMOTE_TIMEOUT_MS,
      )
      val maxFetchBytes = optLong(
        root,
        "maxFetchBytes",
        DEFAULT_REMOTE_MAX_FETCH_BYTES,
        MAX_REMOTE_MAX_FETCH_BYTES,
      )
      return RemoteReadOptions(
        skipCovers,
        mimeType,
        headers,
        timeoutMs,
        maxFetchBytes,
        fallbackToFullDownload,
      )
    }

    private fun optBoolean(root: JSONObject, key: String, fallback: Boolean): Boolean {
      if(!root.has(key) || root.isNull(key)) return fallback
      val value = root.opt(key)
      require(value is Boolean) { "$key must be a boolean." }
      return value
    }

    private fun optString(root: JSONObject, key: String): String? {
      if(!root.has(key) || root.isNull(key)) return null
      val value = root.opt(key)
      require(value is String) { "$key must be a string." }
      return value
    }

    private fun optInteger(root: JSONObject, key: String, fallback: Int, max: Int): Int {
      if(!root.has(key) || root.isNull(key)) return fallback
      val value = root.opt(key)
      require(value is Number) { "$key must be a number." }
      val number = value.toDouble()
      require(number.isFinite() && number == Math.rint(number)) { "$key must be an integer." }
      require(number >= 1.0 && number <= max.toDouble()) {
        "$key must be between 1 and $max."
      }
      return number.toInt()
    }

    private fun optLong(root: JSONObject, key: String, fallback: Long, max: Long): Long {
      if(!root.has(key) || root.isNull(key)) return fallback
      val value = root.opt(key)
      require(value is Number) { "$key must be a number." }
      val number = value.toDouble()
      require(number.isFinite() && number == Math.rint(number)) { "$key must be an integer." }
      require(number >= 1.0 && number <= max.toDouble()) {
        "$key must be between 1 and $max."
      }
      return number.toLong()
    }

    private fun parseHeaders(value: Any?): Map<String, String> {
      if(value == null || value === JSONObject.NULL) return emptyMap()
      require(value is JSONObject) { "headers must be an object with string values." }
      require(value.length() <= REMOTE_HEADER_COUNT_LIMIT) {
        "At most $REMOTE_HEADER_COUNT_LIMIT headers are supported."
      }
      val result = LinkedHashMap<String, String>(value.length())
      val seen = HashSet<String>(value.length())
      val keys = value.keys()
      while(keys.hasNext()) {
        val name = keys.next()
        val headerValue = value.opt(name)
        require(headerValue is String) { "Header '$name' must have a string value." }
        validateHeader(name, headerValue)
        require(seen.add(name.lowercase())) { "Duplicate header '$name' is not allowed." }
        result[name] = headerValue
      }
      return result
    }

    private fun validateHeader(name: String, value: String) {
      require(
        name.isNotEmpty() &&
          name.length <= REMOTE_HEADER_NAME_LIMIT &&
          name.none { it == ':' || it == '\r' || it == '\n' || it.isWhitespace() }
      ) { "Invalid header name." }
      require(name.lowercase() !in FORBIDDEN_HEADERS) { "Header '$name' is not allowed." }
      require(
        value.length <= REMOTE_HEADER_VALUE_LIMIT &&
          value.none { it == '\r' || it == '\n' }
      ) { "Invalid header value for '$name'." }
    }
  }
}
