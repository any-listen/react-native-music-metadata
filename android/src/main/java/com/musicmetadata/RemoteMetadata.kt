package com.musicmetadata

import android.util.Base64
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.GZIPInputStream
import kotlin.math.min

private const val MAX_REMOTE_FILE_BYTES = 16L * 1024 * 1024 * 1024
private const val MAX_REMOTE_URL_LENGTH = 16 * 1024
private const val REMOTE_MAX_REDIRECTS = 5
private const val REMOTE_USER_AGENT = "react-native-music-metadata"
private const val HTTP_RANGE_NOT_SATISFIABLE = 416
private const val MAX_ERROR_BODY_BYTES = 2048

private val CONTENT_RANGE_PATTERN = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE)
private val UNSATISFIED_CONTENT_RANGE_PATTERN = Regex("^bytes\\s+\\*/(\\d+|\\*)$", RegexOption.IGNORE_CASE)
private val SENSITIVE_HEADERS = setOf("authorization", "cookie", "proxy-authorization")

internal sealed class RemoteOpenResult : Closeable {
  class Range(
    val source: HttpRangeSource,
    val streamName: String,
    val extension: String,
  ) : RemoteOpenResult() {
    override fun close() = source.close()
  }

  class Fallback(
    val extensionHint: String?,
    val input: InputStream,
    private val connection: HttpURLConnection,
  ) : RemoteOpenResult() {
    override fun close() {
      try {
        input.close()
      } catch(_: Exception) {
        // Ignore close failures while cleaning up a staged download.
      } finally {
        connection.disconnect()
      }
    }
  }
}

internal object RemoteMetadata {
  fun open(url: String, options: RemoteReadOptions): RemoteOpenResult {
    val originalUri = parseHttpUri(url)
    val baseHeaders = headersForUri(options.headers, originalUri)
    val initialSize = min(REMOTE_CHUNK_SIZE.toLong(), options.maxFetchBytes).toInt().coerceAtLeast(1)
    val outcome = openFollowingRedirects(
      originalUri,
      baseHeaders,
      options.timeoutMs,
      "bytes=0-${initialSize - 1}",
    )
    val connection = outcome.connection
    when(outcome.status) {
      HttpURLConnection.HTTP_PARTIAL -> {
        try {
          val contentEncoding = connection.contentEncoding
          if(!isIdentityEncoding(contentEncoding)) {
            throw IOException(
              "HTTP range responses with Content-Encoding '$contentEncoding' are not supported.",
            )
          }
          val contentRange = parseContentRange(connection.getHeaderField("Content-Range"))
            ?: throw IOException("Server returned an invalid Content-Range header.")
          val total = contentRange.total
          if(total == null) {
            connection.disconnect()
            if(!options.fallbackToFullDownload) {
              throw fallbackRequiredError("Remote server did not report the file size in Content-Range.")
            }
            return downloadFallback(outcome.uri, outcome.headers, options, initialBytes = null)
          }
          val start = contentRange.start
            ?: throw IOException("Server returned an invalid Content-Range header.")
          val end = contentRange.end
            ?: throw IOException("Server returned an invalid Content-Range header.")
          requireRemoteSize(total)
          if(start != 0L || end < start || end > initialSize - 1L || end >= total) {
            throw IOException("Server returned an unexpected Content-Range.")
          }
          val expected = (end - start + 1).toInt()
          if(expected <= 0) throw IOException("Server returned an empty range.")
          if(expected.toLong() > options.maxFetchBytes) {
            throw IOException(
              "Remote metadata read exceeded the ${options.maxFetchBytes} byte fetch limit.",
            )
          }
          val bytes = ByteArray(expected)
          readFully(connection.inputStream, bytes, 0, expected)
          val extension = resolveRemoteExtension(
            outcome.uri.toString(),
            options.mimeType,
            connection.contentType,
            bytes,
          ) ?: "bin"
          val source = HttpRangeSource(
            baseUri = outcome.uri,
            baseHeaders = outcome.headers,
            timeoutMs = options.timeoutMs,
            maxFetchBytes = options.maxFetchBytes,
            size = total,
            initialBytes = if(expected.toLong() == min(REMOTE_CHUNK_SIZE.toLong(), total)) bytes else null,
            initialFetchedBytes = expected.toLong(),
          )
          return RemoteOpenResult.Range(source, "remote.$extension", extension)
        } catch(error: Exception) {
          connection.disconnect()
          throw error
        }
      }
      HttpURLConnection.HTTP_OK -> {
        if(!options.fallbackToFullDownload) {
          connection.disconnect()
          throw fallbackRequiredError("Remote server does not support HTTP range requests.")
        }
        val extension = resolveRemoteExtension(
          outcome.uri.toString(),
          options.mimeType,
          connection.contentType,
          null,
        )
        return wrapFallback(connection, extension)
      }
      HTTP_RANGE_NOT_SATISFIABLE -> {
        val unsatisfied = parseUnsatisfiedContentRange(connection.getHeaderField("Content-Range"))
        val contentType = connection.contentType
        connection.disconnect()
        if(unsatisfied == null) {
          if(!options.fallbackToFullDownload) {
            throw fallbackRequiredError("Remote server returned an unsatisfiable range without a file size.")
          }
          return downloadFallback(
            outcome.uri,
            outcome.headers,
            options,
            initialBytes = null,
          )
        }
        val total = unsatisfied
        requireRemoteSize(total)
        val extension = resolveRemoteExtension(
          outcome.uri.toString(),
          options.mimeType,
          contentType,
          null,
        ) ?: "bin"
        val source = HttpRangeSource(
          baseUri = outcome.uri,
          baseHeaders = outcome.headers,
          timeoutMs = options.timeoutMs,
          maxFetchBytes = options.maxFetchBytes,
          size = total,
          initialBytes = null,
          initialFetchedBytes = 0,
        )
        return RemoteOpenResult.Range(source, "remote.$extension", extension)
      }
      else -> throw httpStatusError(outcome)
    }
  }

  internal fun openFullDownload(url: String, options: RemoteReadOptions): RemoteOpenResult {
    val uri = parseHttpUri(url)
    val headers = headersForUri(options.headers, uri)
    return openFallbackFrom(uri, headers, options.timeoutMs, options.mimeType, null)
  }

  private fun downloadFallback(
    uri: URI,
    headers: Map<String, String>,
    options: RemoteReadOptions,
    initialBytes: ByteArray?,
  ): RemoteOpenResult {
    return openFallbackFrom(uri, headers, options.timeoutMs, options.mimeType, initialBytes)
  }

  private fun openFallbackFrom(
    uri: URI,
    headers: Map<String, String>,
    timeoutMs: Int,
    mimeType: String?,
    initialBytes: ByteArray?,
  ): RemoteOpenResult {
    val outcome = openFollowingRedirects(uri, headers, timeoutMs, null)
    val connection = outcome.connection
    if(outcome.status != HttpURLConnection.HTTP_OK) {
      if(outcome.status == HttpURLConnection.HTTP_PARTIAL) {
        connection.disconnect()
        throw IOException("Remote server returned a partial response without a range request.")
      }
      throw httpStatusError(outcome)
    }
    val extension = resolveRemoteExtension(
      outcome.uri.toString(),
      mimeType,
      connection.contentType,
      initialBytes,
    )
    return wrapFallback(connection, extension)
  }

  private fun wrapFallback(connection: HttpURLConnection, extension: String?): RemoteOpenResult {
    val length = try {
      connection.contentLengthLong
    } catch(_: Exception) {
      -1L
    }
    if(length > MAX_FILE_BYTES) {
      connection.disconnect()
      throw IOException(AUDIO_FILE_TOO_LARGE)
    }
    val input = try {
      decodedBodyStream(connection)
    } catch(error: Exception) {
      connection.disconnect()
      throw error
    }
    return RemoteOpenResult.Fallback(extension, input, connection)
  }

  private fun decodedBodyStream(connection: HttpURLConnection): InputStream {
    val encoding = connection.contentEncoding?.trim()?.lowercase()
    val raw = connection.inputStream
    return when(encoding) {
      null, "", "identity" -> raw
      "gzip", "x-gzip" -> GZIPInputStream(raw)
      else -> {
        raw.close()
        throw IOException("Unsupported Content-Encoding: $encoding")
      }
    }
  }

  private fun headersForUri(headers: Map<String, String>, uri: URI): Map<String, String> {
    val userInfo = uri.userInfo ?: return headers
    if(headers.keys.any { it.equals("Authorization", ignoreCase = true) }) return headers
    val encoded = Base64.encodeToString(userInfo.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    val result = LinkedHashMap(headers)
    result["Authorization"] = "Basic $encoded"
    return result
  }

  private fun parseHttpUri(value: String): URI {
    require(value.isNotBlank()) { "URL must not be empty." }
    require(value.length <= MAX_REMOTE_URL_LENGTH) { "URL is too long." }
    val uri = try {
      URI(value)
    } catch(error: Exception) {
      throw IllegalArgumentException("Invalid URL.", error)
    }
    val scheme = uri.scheme?.lowercase()
    require(scheme == "http" || scheme == "https") {
      "Only http:// and https:// URLs are supported."
    }
    require(!uri.host.isNullOrEmpty()) { "URL must include a host." }
    return uri
  }

  private fun requireRemoteSize(size: Long) {
    require(size in 0L..MAX_REMOTE_FILE_BYTES) { "Remote file exceeds the remote size limit." }
  }

  private fun fallbackRequiredError(reason: String): IOException =
    IOException("$reason Set fallbackToFullDownload to true to allow a full download.")

  private fun sameOrigin(first: URI, second: URI): Boolean =
    first.scheme.equals(second.scheme, ignoreCase = true) &&
      first.host.equals(second.host, ignoreCase = true) &&
      effectivePort(first) == effectivePort(second)

  private fun effectivePort(uri: URI): Int = when {
    uri.port != -1 -> uri.port
    uri.scheme.equals("https", ignoreCase = true) -> 443
    else -> 80
  }

  private fun dropSensitiveHeaders(headers: Map<String, String>): Map<String, String> =
    headers.filterKeys { it.lowercase() !in SENSITIVE_HEADERS }

  private fun openConnection(
    uri: URI,
    headers: Map<String, String>,
    timeoutMs: Int,
  ): HttpURLConnection {
    val connection = try {
      uri.toURL().openConnection() as HttpURLConnection
    } catch(error: Exception) {
      throw IOException("Unable to open URL: ${uri.host}", error)
    }
    connection.instanceFollowRedirects = false
    connection.connectTimeout = timeoutMs
    connection.readTimeout = timeoutMs
    connection.useCaches = false
    connection.requestMethod = "GET"
    connection.setRequestProperty("Accept-Encoding", "identity")
    if(headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
      connection.setRequestProperty("User-Agent", REMOTE_USER_AGENT)
    }
    for((name, value) in headers) {
      if(name.equals("Range", ignoreCase = true) ||
        name.equals("Accept-Encoding", ignoreCase = true)) continue
      connection.setRequestProperty(name, value)
    }
    return connection
  }

  internal fun openFollowingRedirects(
    uri: URI,
    headers: Map<String, String>,
    timeoutMs: Int,
    rangeHeader: String?,
  ): RequestOutcome {
    var currentUri = uri
    var currentHeaders = headersForUri(headers, currentUri)
    var redirects = 0
    while(true) {
      val connection = openConnection(currentUri, currentHeaders, timeoutMs)
      if(rangeHeader != null) connection.setRequestProperty("Range", rangeHeader)
      val status = try {
        connection.responseCode
      } catch(error: IOException) {
        connection.disconnect()
        throw error
      }
      if(status in 300..399 && status != HttpURLConnection.HTTP_NOT_MODIFIED) {
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        if(location.isNullOrBlank()) {
          throw IOException("HTTP $status redirect without a Location header.")
        }
        if(location.any { it == '\r' || it == '\n' }) {
          throw IOException("Invalid redirect location.")
        }
        if(++redirects > REMOTE_MAX_REDIRECTS) throw IOException("Too many HTTP redirects.")
        val nextUri = try {
          currentUri.resolve(location)
        } catch(error: Exception) {
          throw IOException("Invalid redirect location.", error)
        }
        if(nextUri.toString().length > MAX_REMOTE_URL_LENGTH) {
          throw IOException("Redirect URL is too long.")
        }
        val scheme = nextUri.scheme?.lowercase()
        if((scheme != "http" && scheme != "https") || nextUri.host.isNullOrEmpty()) {
          throw IOException("Redirect to an unsupported URL.")
        }
        if(!sameOrigin(currentUri, nextUri)) {
          currentHeaders = dropSensitiveHeaders(currentHeaders)
        }
        currentUri = nextUri
        currentHeaders = headersForUri(currentHeaders, currentUri)
        continue
      }
      return RequestOutcome(connection, currentUri, currentHeaders, status)
    }
  }

  internal fun httpStatusError(outcome: RequestOutcome): IOException {
    val connection = outcome.connection
    val status = outcome.status
    val message = connection.responseMessage.orEmpty()
    val detail = try {
      connection.errorStream?.use { stream -> readLimitedText(stream, MAX_ERROR_BODY_BYTES) }
    } catch(_: Exception) {
      null
    }
    connection.disconnect()
    val text = buildString {
      append("HTTP ")
      append(status)
      if(message.isNotBlank()) append(' ').append(sanitizeErrorText(message))
      val trimmed = detail?.let { sanitizeErrorText(it).trim() }.orEmpty()
      if(trimmed.isNotEmpty()) append(": ").append(trimmed)
    }
    return IOException(text)
  }

  private fun sanitizeErrorText(value: String): String = buildString(value.length) {
    for(character in value) {
      append(
        if(character == '\n' || character == '\r' || character == '\t' || character >= ' ')
          character
        else ' ',
      )
    }
  }

  private fun readLimitedText(stream: InputStream, limit: Int): String {
    val buffer = ByteArray(limit)
    var total = 0
    while(total < limit) {
      val count = stream.read(buffer, total, limit - total)
      if(count < 0) break
      if(count == 0) continue
      total += count
    }
    return String(buffer, 0, total, Charsets.UTF_8)
  }

  internal fun isIdentityEncoding(encoding: String?): Boolean {
    val normalized = encoding?.trim()?.lowercase()
    return normalized.isNullOrEmpty() || normalized == "identity"
  }

  internal fun parseContentRange(value: String?): ContentRange? {
    val match = CONTENT_RANGE_PATTERN.matchEntire(value?.trim() ?: return null) ?: return null
    return ContentRange(
      start = match.groupValues[1].toLongOrNull(),
      end = match.groupValues[2].toLongOrNull(),
      total = match.groupValues[3].toLongOrNull(),
    )
  }

  private fun parseUnsatisfiedContentRange(value: String?): Long? {
    val match = UNSATISFIED_CONTENT_RANGE_PATTERN.matchEntire(value?.trim() ?: return null)
      ?: return null
    return match.groupValues[1].toLongOrNull()
  }

  internal fun readFully(input: InputStream, target: ByteArray, offset: Int, length: Int) {
    input.use { stream ->
      var read = 0
      while(read < length) {
        val count = stream.read(target, offset + read, length - read)
        if(count < 0) throw IOException("Unexpected end of HTTP response.")
        if(count == 0) continue
        read += count
      }
    }
  }

  private fun resolveRemoteExtension(
    url: String,
    mimeHint: String?,
    contentType: String?,
    bytes: ByteArray?,
  ): String? {
    return extensionFromUrl(url)
      ?: audioExtensionFromMimeType(mimeHint)
      ?: audioExtensionFromMimeType(contentType)
      ?: bytes?.let { detectAudioExtension(it) }
  }

  internal data class ContentRange(val start: Long?, val end: Long?, val total: Long?)
  internal data class RequestOutcome(
    val connection: HttpURLConnection,
    val uri: URI,
    val headers: Map<String, String>,
    val status: Int,
  )
}
