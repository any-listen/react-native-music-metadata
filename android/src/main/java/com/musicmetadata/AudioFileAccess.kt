package com.musicmetadata

import android.net.Uri
import android.util.Base64
import com.facebook.react.bridge.ReactApplicationContext
import java.io.File
import java.io.FileOutputStream

internal class AudioFileAccess(private val context: ReactApplicationContext) {

  private val resolver get() = context.contentResolver
  private val cacheDir get() = context.cacheDir

  fun withInputFile(path: String, block: (File) -> String?): String? {
    require(!path.startsWith("http://", true) && !path.startsWith("https://", true)) {
      "Network URLs are not supported here. Use readMetadataUrl or readMetadataFullUrl for http(s) URLs."
    }
    if (path.startsWith("content://", true)) {
      val uri = Uri.parse(path)
      return withStagedAudioFile(
        prefix = "content",
        extensionHint = extensionFromDocumentUri(resolver, uri),
        populate = { file ->
          val input = resolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Unable to open document URI.")
          input.use { source ->
            file.outputStream().use { sink ->
              copyWithLimit(source, sink, MAX_FILE_BYTES, AUDIO_FILE_TOO_LARGE)
            }
          }
        },
      ) { file ->
        block(file)
      }
    }
    val file = pathToFile(path)
    require(file.isFile && file.canRead()) { "File is not readable." }
    require(file.length() <= MAX_FILE_BYTES) { AUDIO_FILE_TOO_LARGE }
    return block(file)
  }

  fun withOutputFile(path: String, block: (File) -> Unit) {
    if (path.startsWith("content://", true)) {
      val uri = Uri.parse(path)
      withStagedAudioFile(
        prefix = "write",
        extensionHint = extensionFromDocumentUri(resolver, uri),
        populate = { file ->
          val input = resolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Unable to open document URI for writing.")
          input.use { source ->
            file.outputStream().use { sink ->
              copyWithLimit(source, sink, MAX_FILE_BYTES, AUDIO_FILE_TOO_LARGE)
            }
          }
        },
      ) { file ->
        require(file.length() <= MAX_FILE_BYTES) { AUDIO_FILE_TOO_LARGE }
        block(file)
        require(file.length() <= MAX_FILE_BYTES) { AUDIO_FILE_TOO_LARGE }
        val output = resolver.openOutputStream(uri, "wt")
          ?: throw IllegalArgumentException("Unable to write document URI.")
        output.use { sink ->
          file.inputStream().use { source ->
            copyWithLimit(source, sink, MAX_FILE_BYTES, AUDIO_FILE_TOO_LARGE)
          }
        }
      }
    } else {
      val file = pathToFile(path)
      require(file.isFile && file.canRead() && file.canWrite()) { "File is not writable." }
      require(file.length() <= MAX_FILE_BYTES) { AUDIO_FILE_TOO_LARGE }
      block(file)
    }
  }

  fun withBufferFile(
    base64: String,
    mimeType: String?,
    block: (File) -> String?,
  ): String? {
    require(base64.length <= MAX_BASE64_CHARS) { "Encoded audio buffer exceeds the 128 MiB limit." }
    var bytes: ByteArray? = try {
      Base64.decode(base64, Base64.DEFAULT)
    } catch (error: IllegalArgumentException) {
      throw IllegalArgumentException("Audio buffer is not valid base64.", error)
    }
    require(requireNotNull(bytes).size <= MAX_BUFFER_BYTES) {
      "Audio buffer exceeds the 128 MiB limit."
    }
    val extensionHint = detectAudioExtension(requireNotNull(bytes)) ?: extensionFromMimeType(mimeType)
    return withStagedAudioFile(
      prefix = "buffer",
      extensionHint = extensionHint,
      populate = { file ->
        val data = requireNotNull(bytes)
        FileOutputStream(file).use { it.write(data) }
        bytes = null
      },
      allowUnknownFormat = true,
    ) { file ->
      block(file)
    }
  }

  internal fun <T> withStagedAudioFile(
    prefix: String,
    extensionHint: String?,
    populate: (File) -> Unit,
    allowUnknownFormat: Boolean = false,
    block: (File) -> T,
  ): T {
    val staged = File.createTempFile("music-metadata-$prefix-", ".tmp", cacheDir)
    var audioFile: File? = null
    try {
      populate(staged)
      require(staged.length() <= MAX_FILE_BYTES) { AUDIO_FILE_TOO_LARGE }
      val extension = extensionHint?.takeIf { isKnownAudioExtension(it) }
        ?: detectAudioExtension(staged)
        ?: if (allowUnknownFormat) "bin" else
          throw IllegalArgumentException("Unable to determine the audio format from this file.")
      val target = File(staged.parentFile, "${staged.nameWithoutExtension}.$extension")
      if (!staged.renameTo(target)) throw IllegalStateException("Unable to prepare audio file.")
      audioFile = target
      return block(target)
    } finally {
      staged.delete()
      audioFile?.delete()
    }
  }
}
