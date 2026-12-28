package com.musicmetadata

import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MusicMetadataModule(reactContext: ReactApplicationContext) :
  NativeMusicMetadataSpec(reactContext) {

  private val fileAccess = AudioFileAccess(reactContext)
  private val activeRemoteResources = ConcurrentHashMap.newKeySet<Closeable>()

  private val readExecutor = ThreadPoolExecutor(
    READ_THREAD_COUNT,
    READ_THREAD_COUNT,
    THREAD_KEEP_ALIVE_SECONDS,
    TimeUnit.SECONDS,
    LinkedBlockingQueue(),
    namedThreadFactory("music-metadata-read-"),
  ).apply { allowCoreThreadTimeOut(true) }

  private val writeExecutor = ThreadPoolExecutor(
    1,
    1,
    THREAD_KEEP_ALIVE_SECONDS,
    TimeUnit.SECONDS,
    ArrayBlockingQueue(WRITE_QUEUE_CAPACITY),
    namedThreadFactory("music-metadata-write-"),
    ThreadPoolExecutor.AbortPolicy(),
  ).apply { allowCoreThreadTimeOut(true) }

  override fun readMetadata(
    filePath: String,
    full: Boolean,
    skipCovers: Boolean,
    promise: Promise,
  ) {
    executeRead(promise) {
      fileAccess.withInputFile(filePath) { nativeReadMetadata(it.absolutePath, full, skipCovers) }
    }
  }

  override fun readMetadataBuffer(
    base64Buffer: String,
    full: Boolean,
    mimeType: String?,
    skipCovers: Boolean,
    promise: Promise,
  ) {
    executeRead(promise) {
      fileAccess.withBufferFile(base64Buffer, mimeType) {
        nativeReadMetadata(it.absolutePath, full, skipCovers)
      }
    }
  }

  override fun readMetadataUrl(
    url: String,
    full: Boolean,
    optionsJson: String,
    promise: Promise,
  ) {
    executeRead(promise) {
      val options = RemoteReadOptions.parse(optionsJson)
      readMetadataFromUrl(url, options, full)
    }
  }

  private fun readMetadataFromUrl(
    url: String,
    options: RemoteReadOptions,
    full: Boolean,
  ): String? {
    val opened = RemoteMetadata.open(url, options)
    try {
      return when (opened) {
        is RemoteOpenResult.Range -> {
          activeRemoteResources.add(opened.source)
          try {
            val result = try {
              nativeReadMetadataFromSource(
                opened.source,
                opened.streamName,
                opened.extension,
                full,
                options.skipCovers,
              )
            } catch (error: Exception) {
              if (options.fallbackToFullDownload && opened.source.rangeUnsupported()) {
                opened.source.close()
                return readMetadataFromFullDownload(url, options, full)
              }
              throw error
            }
            opened.source.lastError()?.let { errorMessage ->
              if (options.fallbackToFullDownload && opened.source.rangeUnsupported()) {
                opened.source.close()
                return readMetadataFromFullDownload(url, options, full)
              }
              throw IOException(errorMessage)
            }
            result
          } finally {
            activeRemoteResources.remove(opened.source)
          }
        }
        is RemoteOpenResult.Fallback -> parseStagedRemoteFile(opened, options, full)
      }
    } finally {
      opened.close()
    }
  }

  private fun readMetadataFromFullDownload(
    url: String,
    options: RemoteReadOptions,
    full: Boolean,
  ): String? {
    val opened = RemoteMetadata.openFullDownload(url, options)
    try {
      return when (opened) {
        is RemoteOpenResult.Fallback -> parseStagedRemoteFile(opened, options, full)
        is RemoteOpenResult.Range ->
          throw IOException("Remote server returned a range response without a range request.")
      }
    } finally {
      opened.close()
    }
  }

  private fun parseStagedRemoteFile(
    opened: RemoteOpenResult.Fallback,
    options: RemoteReadOptions,
    full: Boolean,
  ): String? {
    activeRemoteResources.add(opened)
    try {
      return fileAccess.withStagedAudioFile(
        prefix = "download",
        extensionHint = opened.extensionHint,
        populate = { file ->
          try {
            opened.input.use { input ->
              file.outputStream().use { sink ->
                copyWithLimit(input, sink, MAX_FILE_BYTES, AUDIO_FILE_TOO_LARGE)
              }
            }
          } finally {
            opened.close()
          }
        },
        allowUnknownFormat = true,
      ) { file ->
        nativeReadMetadata(file.absolutePath, full, options.skipCovers)
      }
    } finally {
      activeRemoteResources.remove(opened)
    }
  }

  override fun readPic(filePath: String, isReadFile: Boolean, promise: Promise) {
    executeRead(promise) {
      val sidecar = if (isReadFile) {
        findSidecar(filePath, listOf("jpg", "jpeg", "png"), listOf("cover", "Cover"))
      } else {
        null
      }
      if (sidecar != null) {
        encodeSidecarPicture(sidecar)
      } else {
        fileAccess.withInputFile(filePath) { nativeReadPic(it.absolutePath) }
      }
    }
  }

  override fun readLyric(filePath: String, isReadFile: Boolean, promise: Promise) {
    executeRead(promise) {
      val sidecar = if (isReadFile) findSidecar(filePath, listOf("lrc")) else null
      if (sidecar != null) {
        sidecar.readText(Charsets.UTF_8)
      } else {
        fileAccess.withInputFile(filePath) { nativeReadLyric(it.absolutePath) }.orEmpty()
      }
    }
  }

  override fun writeMetadata(
    filePath: String,
    metadata: ReadableMap,
    isOverwrite: Boolean,
    promise: Promise,
  ) {
    executeWrite(promise) {
      val pictures = metadata.pictureInputs()?.also { pictureInputs ->
        require(pictureInputs.size <= MAX_PICTURES) { "At most $MAX_PICTURES embedded pictures are supported." }
        require(pictureInputs.all { it.data.length <= MAX_PICTURE_BASE64_CHARS }) {
          "Each embedded picture must be no larger than 32 MiB."
        }
      }
      fileAccess.withOutputFile(filePath) { file ->
        nativeWriteMetadata(
          file.absolutePath,
          metadata.stringOrNull("title"),
          metadata.stringArrayOrNull("artists"),
          metadata.stringOrNull("album"),
          metadata.stringOrNull("date"),
          metadata.numberStringOrNull("year"),
          metadata.stringOrNull("releaseDate"),
          metadata.numberStringOrNull("trackNumber"),
          metadata.numberStringOrNull("discNumber"),
          metadata.stringOrNull("lyrics"),
          pictures?.map { it.data }?.toTypedArray(),
          pictures?.map { it.format }?.toTypedArray(),
          pictures?.map { it.type.orEmpty() }?.toTypedArray(),
          isOverwrite,
        )
      }
    }
  }

  override fun invalidate() {
    super.invalidate()
    activeRemoteResources.forEach { resource ->
      try {
        resource.close()
      } catch(_: Exception) {
        // Ignore cleanup failures while the module is being invalidated.
      }
    }
    activeRemoteResources.clear()
    readExecutor.shutdownNow().forEach { (it as? PromiseTask)?.cancel("Metadata reader is stopped.") }
    writeExecutor.shutdownNow().forEach { (it as? PromiseTask)?.cancel("Metadata writer is stopped.") }
  }

  private fun executeRead(promise: Promise, block: () -> String?) {
    val task = PromiseTask(promise) {
      try {
        promise.resolve(block())
      } catch (error: Exception) {
        promise.reject("E_READ_METADATA", error.message, error)
      }
    }
    try {
      readExecutor.execute(task)
    } catch (error: RejectedExecutionException) {
      promise.reject("E_MODULE_INVALIDATED", "Metadata reader is stopped.", error)
    }
  }

  private fun executeWrite(promise: Promise, block: () -> Unit) {
    val task = PromiseTask(promise) {
      try {
        block()
        promise.resolve(null)
      } catch (error: Exception) {
        promise.reject("E_WRITE_METADATA", error.message, error)
      }
    }
    try {
      writeExecutor.execute(task)
    } catch (error: RejectedExecutionException) {
      if (writeExecutor.isShutdown) {
        promise.reject("E_MODULE_INVALIDATED", "Metadata writer is stopped.", error)
      } else {
        promise.reject(
          "E_WRITE_QUEUE_FULL",
          "Write queue is full (maximum $WRITE_QUEUE_CAPACITY pending writes).",
          error,
        )
      }
    }
  }

  private class PromiseTask(
    private val promise: Promise,
    private val work: () -> Unit,
  ) : Runnable {
    override fun run() = work()

    fun cancel(message: String) {
      promise.reject("E_MODULE_INVALIDATED", message)
    }
  }

  private fun ReadableMap.stringOrNull(key: String): String? =
    if (hasKey(key) && !isNull(key)) getString(key) else null

  private fun ReadableMap.numberStringOrNull(key: String): String? {
    if (!hasKey(key) || isNull(key)) return null
    val value = getDouble(key)
    require(value.isFinite()) { "$key must be a finite number." }
    return value.toLong().toString()
  }

  private fun ReadableMap.stringArrayOrNull(key: String): Array<String>? {
    if (!hasKey(key) || isNull(key)) return null
    val array = getArray(key) ?: return null
    return Array(array.size()) { index -> array.getString(index).orEmpty() }
  }

  private data class PictureInput(val data: String, val format: String, val type: String?)

  private fun ReadableMap.pictureInputs(): Array<PictureInput>? {
    if (!hasKey("picture") || isNull("picture")) return null
    val array: ReadableArray = getArray("picture") ?: return null
    return Array(array.size()) { index ->
      val picture = requireNotNull(array.getMap(index)) { "Picture entries must be objects." }
      PictureInput(
        data = picture.stringOrNull("data") ?: "",
        format = picture.stringOrNull("format") ?: "",
        type = picture.stringOrNull("type"),
      )
    }
  }

  private external fun nativeReadMetadata(path: String, full: Boolean, skipCovers: Boolean): String?
  private external fun nativeReadMetadataFromSource(
    source: Any,
    name: String,
    extension: String,
    full: Boolean,
    skipCovers: Boolean,
  ): String?
  private external fun nativeReadPic(path: String): String?
  private external fun nativeReadLyric(path: String): String?
  private external fun nativeWriteMetadata(
    path: String,
    title: String?,
    artists: Array<String>?,
    album: String?,
    date: String?,
    year: String?,
    releaseDate: String?,
    trackNumber: String?,
    discNumber: String?,
    lyrics: String?,
    pictures: Array<String>?,
    pictureFormats: Array<String>?,
    pictureTypes: Array<String>?,
    overwrite: Boolean,
  )

  init {
    System.loadLibrary("musicmetadata")
  }

  companion object {
    const val NAME = NativeMusicMetadataSpec.NAME
    private const val WRITE_QUEUE_CAPACITY = 50
    private const val THREAD_KEEP_ALIVE_SECONDS = 30L
    private val READ_THREAD_COUNT =
      (Runtime.getRuntime().availableProcessors() + 1).coerceIn(2, 8)

    private fun namedThreadFactory(prefix: String): ThreadFactory {
      val counter = AtomicInteger(1)
      return ThreadFactory { runnable -> Thread(runnable, "$prefix${counter.getAndIncrement()}") }
    }
  }
}
