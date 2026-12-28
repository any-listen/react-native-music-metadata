package com.musicmetadata

import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.math.min

internal const val REMOTE_CHUNK_SIZE = 32 * 1024

private const val REMOTE_MAX_RANGE_REQUEST_BYTES = 4 * 1024 * 1024
private const val REMOTE_LARGE_READ_LIMIT = 512 * 1024
private const val REMOTE_MAX_PREFETCH_CHUNKS = 32
private const val REMOTE_CACHE_LIMIT_BYTES = 8L * 1024 * 1024

internal class HttpRangeSource(
  private val baseUri: URI,
  private val baseHeaders: Map<String, String>,
  private val timeoutMs: Int,
  private val maxFetchBytes: Long,
  private val size: Long,
  initialBytes: ByteArray?,
  initialFetchedBytes: Long,
) : Closeable {
  private val cache = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {}
  private var cacheBytes = 0L
  private var totalFetched = initialFetchedBytes
  private var prefetchChunkCount = 1
  private var lastFetchEnd = -1L
  private var currentUri = baseUri
  private var currentHeaders = baseHeaders

  @Volatile private var failure: String? = null
  @Volatile private var closed = false
  @Volatile private var rangeUnsupported = false
  @Volatile private var activeConnection: HttpURLConnection? = null

  init {
    if(initialBytes != null) {
      insertCache(0, initialBytes)
      lastFetchEnd = initialBytes.size.toLong()
    }
  }

  fun length(): Long = size

  fun lastError(): String? = failure

  fun rangeUnsupported(): Boolean = rangeUnsupported

  @Synchronized
  fun read(offset: Long, length: Int): ByteArray {
    if(length <= 0) return ByteArray(0)
    if(offset < 0 || offset >= size) return ByteArray(0)
    val actualLength = min(length.toLong(), size - offset).toInt()
    if(actualLength <= 0) return ByteArray(0)
    failure?.let { return ByteArray(0) }
    if(closed) {
      failure = "Remote metadata source is closed."
      return ByteArray(0)
    }
    try {
      return if(actualLength > REMOTE_LARGE_READ_LIMIT) {
        readLarge(offset, actualLength)
      } else {
        readSmall(offset, actualLength)
      }
    } catch(error: Exception) {
      failure = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
      return ByteArray(0)
    }
  }

  override fun close() {
    closed = true
    if(failure == null) failure = "Remote metadata source is closed."
    activeConnection?.let { connection ->
      try {
        connection.disconnect()
      } catch(_: Exception) {
        // Ignore disconnect failures.
      }
    }
    activeConnection = null
  }

  private fun readSmall(offset: Long, length: Int): ByteArray {
    val result = ByteArray(length)
    var filled = 0
    while(filled < length) {
      val position = offset + filled
      val chunkStart = (position / REMOTE_CHUNK_SIZE) * REMOTE_CHUNK_SIZE
      val chunk = cache[chunkStart] ?: fetchChunk(chunkStart, offset + length)
      val inChunk = (position - chunkStart).toInt()
      if(inChunk >= chunk.size) throw IOException("Unexpected end of remote data.")
      val copyLength = min(chunk.size - inChunk, length - filled)
      System.arraycopy(chunk, inChunk, result, filled, copyLength)
      filled += copyLength
    }
    return result
  }

  private fun readLarge(offset: Long, length: Int): ByteArray {
    val prefixChunk = cache[0L]
    val cachedPrefix = if(prefixChunk != null && offset < prefixChunk.size) {
      val startInChunk = offset.toInt()
      min(prefixChunk.size - startInChunk, length)
    } else {
      0
    }
    val remaining = length - cachedPrefix
    if(remaining.toLong() > maxFetchBytes - totalFetched) {
      throw IOException("Remote metadata read exceeded the $maxFetchBytes byte fetch limit.")
    }
    val result = ByteArray(length)
    if(cachedPrefix > 0) {
      System.arraycopy(prefixChunk!!, offset.toInt(), result, 0, cachedPrefix)
    }
    if(remaining > 0) {
      val bytes = fetchRange(offset + cachedPrefix, remaining)
      System.arraycopy(bytes, 0, result, cachedPrefix, remaining)
    }
    lastFetchEnd = offset + length
    prefetchChunkCount = 1
    return result
  }

  private fun fetchChunk(chunkStart: Long, requiredEndExclusive: Long): ByteArray {
    if(closed) throw IOException("Remote metadata source is closed.")
    val neededChunks =
      ((requiredEndExclusive - chunkStart + REMOTE_CHUNK_SIZE - 1) / REMOTE_CHUNK_SIZE)
        .coerceAtLeast(1L)
    if(chunkStart == lastFetchEnd) {
      prefetchChunkCount = min(prefetchChunkCount * 2, REMOTE_MAX_PREFETCH_CHUNKS)
    } else {
      prefetchChunkCount = 1
    }
    val chunks = maxOf(neededChunks, prefetchChunkCount.toLong())
    val fetchEndExclusive = min(size, chunkStart + chunks * REMOTE_CHUNK_SIZE)
    if(fetchEndExclusive <= chunkStart) throw IOException("Read past the end of the remote file.")
    val bytes = fetchRange(chunkStart, (fetchEndExclusive - chunkStart).toInt())
    var offset = 0
    while(offset < bytes.size) {
      val count = min(REMOTE_CHUNK_SIZE, bytes.size - offset)
      val key = chunkStart + offset
      val chunk = if(offset == 0 && count == bytes.size) bytes else bytes.copyOfRange(offset, offset + count)
      insertCache(key, chunk)
      offset += count
    }
    lastFetchEnd = fetchEndExclusive
    return cache[chunkStart] ?: throw IOException("Remote data was not cached.")
  }

  private fun insertCache(key: Long, value: ByteArray) {
    val previous = cache.put(key, value)
    if(previous != null) cacheBytes -= previous.size
    cacheBytes += value.size
    while(cacheBytes > REMOTE_CACHE_LIMIT_BYTES && cache.isNotEmpty()) {
      val iterator = cache.entries.iterator()
      val eldest = iterator.next()
      cacheBytes -= eldest.value.size
      iterator.remove()
    }
  }

  private fun fetchRange(start: Long, length: Int): ByteArray {
    if(length <= 0) return ByteArray(0)
    val result = ByteArray(length)
    var filled = 0
    while(filled < length) {
      if(closed) throw IOException("Remote metadata source is closed.")
      val requestStart = start + filled
      val requestLength = min(length - filled, REMOTE_MAX_RANGE_REQUEST_BYTES)
      val requestEnd = requestStart + requestLength - 1L
      if(requestEnd >= size) throw IOException("Read past the end of the remote file.")
      if(totalFetched + requestLength > maxFetchBytes) {
        throw IOException("Remote metadata read exceeded the $maxFetchBytes byte fetch limit.")
      }
      val outcome = RemoteMetadata.openFollowingRedirects(
        currentUri,
        currentHeaders,
        timeoutMs,
        "bytes=$requestStart-$requestEnd",
      )
      val connection = outcome.connection
      activeConnection = connection
      try {
        if(outcome.status != HttpURLConnection.HTTP_PARTIAL) {
          if(outcome.status == HttpURLConnection.HTTP_OK) {
            rangeUnsupported = true
            throw IOException("Remote server does not support HTTP range requests.")
          }
          throw RemoteMetadata.httpStatusError(outcome)
        }
        val contentEncoding = connection.contentEncoding
        if(!RemoteMetadata.isIdentityEncoding(contentEncoding)) {
          throw IOException(
            "HTTP range responses with Content-Encoding '$contentEncoding' are not supported.",
          )
        }
        val contentRange = RemoteMetadata.parseContentRange(connection.getHeaderField("Content-Range"))
          ?: throw IOException("Server returned an invalid Content-Range header.")
        val rangeStart = contentRange.start
          ?: throw IOException("Server returned an invalid Content-Range header.")
        val rangeEnd = contentRange.end
          ?: throw IOException("Server returned an invalid Content-Range header.")
        val total = contentRange.total
          ?: throw IOException("Server did not report the remote file size.")
        if(total != size) {
          throw IOException("Remote file changed while reading (expected $size bytes, got $total).")
        }
        if(rangeStart != requestStart) {
          throw IOException("Server returned an unexpected range start.")
        }
        if(rangeEnd < rangeStart || rangeEnd > requestEnd) {
          throw IOException("Server returned a range outside the requested bounds.")
        }
        val received = (rangeEnd - rangeStart + 1).toInt()
        if(received <= 0 || received > requestLength) {
          throw IOException("Server returned an invalid range length.")
        }
        if(totalFetched + received > maxFetchBytes) {
          throw IOException("Remote metadata read exceeded the $maxFetchBytes byte fetch limit.")
        }
        RemoteMetadata.readFully(connection.inputStream, result, filled, received)
        filled += received
        totalFetched += received
        currentUri = outcome.uri
        currentHeaders = outcome.headers
      } catch(error: Exception) {
        connection.disconnect()
        throw error
      } finally {
        if(activeConnection === connection) activeConnection = null
      }
    }
    return result
  }
}
