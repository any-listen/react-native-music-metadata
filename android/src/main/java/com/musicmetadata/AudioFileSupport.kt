package com.musicmetadata

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal const val BUFFER_SIZE = 64 * 1024
internal const val MAX_FILE_BYTES = 512L * 1024 * 1024
internal const val MAX_BUFFER_BYTES = 128L * 1024 * 1024
internal const val MAX_BASE64_CHARS = 4 * MAX_BUFFER_BYTES / 3 + 8
internal const val MAX_PICTURE_BYTES = 32L * 1024 * 1024
internal const val MAX_PICTURE_BASE64_CHARS = 4 * MAX_PICTURE_BYTES / 3 + 8
internal const val MAX_PICTURES = 8
internal const val AUDIO_FILE_TOO_LARGE = "Audio file exceeds the 512 MiB limit."

private val AUDIO_EXTENSIONS = setOf(
  "mp3", "flac", "ogg", "opus", "oga", "wav", "wave", "aiff", "aif", "m4a", "mp4",
  "aac", "wma", "asf", "ape", "wv", "tta", "dsf", "dff", "mpc", "spx", "tak",
)

internal fun isKnownAudioExtension(extension: String?): Boolean =
  extension != null && extension in AUDIO_EXTENSIONS

internal fun extensionFromMimeType(mimeType: String?): String? {
  val normalized = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return null
  return when (normalized) {
    "audio/mpeg", "audio/mp3", "audio/x-mpeg" -> "mp3"
    "audio/flac", "audio/x-flac" -> "flac"
    "audio/ogg", "application/ogg" -> "ogg"
    "audio/opus" -> "opus"
    "audio/wav", "audio/wave", "audio/x-wav" -> "wav"
    "audio/aiff", "audio/x-aiff" -> "aiff"
    "audio/mp4", "audio/x-m4a" -> "m4a"
    "audio/aac", "audio/aacp" -> "aac"
    "audio/x-ms-wma", "audio/x-ms-asf" -> "wma"
    "audio/ape", "audio/x-ape" -> "ape"
    "audio/wavpack", "audio/x-wavpack" -> "wv"
    else -> null
  }
}

internal fun audioExtensionFromMimeType(mimeType: String?): String? {
  extensionFromMimeType(mimeType)?.let { return it }
  return try {
    val normalized = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return null
    if (normalized.isEmpty()) return null
    MimeTypeMap.getSingleton().getExtensionFromMimeType(normalized)
      ?.lowercase()
      ?.takeIf { it in AUDIO_EXTENSIONS }
  } catch (_: Exception) {
    null
  }
}

internal fun extensionFromUrl(url: String): String? {
  val path = try {
    Uri.parse(url).path
  } catch (_: Exception) {
    null
  } ?: return null
  val extension = path.substringAfterLast('.', "").lowercase()
  return extension.takeIf { it.isNotEmpty() && it in AUDIO_EXTENSIONS }
}

internal fun extensionFromDocumentUri(resolver: ContentResolver, uri: Uri): String? {
  val displayName = try {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) cursor.getString(0) else null
    }
  } catch (_: Exception) {
    null
  }
  val nameExtension = displayName?.substringAfterLast('.', "")?.lowercase()
  if (!nameExtension.isNullOrEmpty() && nameExtension in AUDIO_EXTENSIONS) return nameExtension

  val mimeType = try {
    resolver.getType(uri)
  } catch (_: Exception) {
    null
  }
  return audioExtensionFromMimeType(mimeType)
}

internal fun pathToFile(path: String): File {
  val uri = Uri.parse(path)
  val scheme = uri.scheme
  require(scheme.isNullOrEmpty() || scheme.equals("file", true)) {
    "Only local file paths and content:// document URIs are supported: $path, but got scheme $scheme"
  }
  if (scheme.equals("file", true)) {
    val uriPath = uri.path
    require(!uriPath.isNullOrEmpty()) { "Invalid file URI: $path" }
    return File(uriPath)
  }
  return File(path)
}

internal fun copyWithLimit(
  input: InputStream,
  output: OutputStream,
  maxBytes: Long,
  tooLargeMessage: String,
) {
  val buffer = ByteArray(BUFFER_SIZE)
  var total = 0L
  while (true) {
    val read = input.read(buffer)
    if (read < 0) break
    if (read == 0) continue
    total += read
    require(total <= maxBytes) { tooLargeMessage }
    output.write(buffer, 0, read)
  }
}

internal fun findSidecar(
  path: String,
  extensions: List<String>,
  fallbackStems: List<String> = emptyList(),
): File? {
  if (path.startsWith("content://", true)) return null
  val file = pathToFile(path)
  if (!file.isAbsolute) return null
  val parent = file.parentFile ?: return null
  val stems = ArrayList<String>(fallbackStems.size + 1)
  stems.add(file.nameWithoutExtension)
  stems.addAll(fallbackStems)
  for (extension in extensions) {
    for (stem in stems) {
      val candidate = File(parent, "$stem.$extension")
      if (candidate.isFile && candidate.canRead() && candidate.length() <= MAX_PICTURE_BYTES) {
        return candidate
      }
    }
  }
  return null
}

internal fun detectAudioExtension(file: File): String? {
  val header = ByteArray(16)
  val count = file.inputStream().use { input ->
    var total = 0
    while (total < header.size) {
      val read = input.read(header, total, header.size - total)
      if (read < 0) break
      total += read
    }
    total
  }
  return detectAudioExtension(if (count == header.size) header else header.copyOf(count))
}

private val ASF_HEADER_GUID = byteArrayOf(
  0x30, 0x26, 0xB2.toByte(), 0x75, 0x8E.toByte(), 0x66, 0xCF.toByte(), 0x11,
  0xA6.toByte(), 0xD9.toByte(), 0x00, 0xAA.toByte(), 0x00, 0x62, 0xCE.toByte(), 0x6C,
)

internal fun detectAudioExtension(bytes: ByteArray): String? = when {
  bytes.startsWith(ASF_HEADER_GUID) -> "wma"
  bytes.matchesAscii(0, "fLaC") -> "flac"
  bytes.matchesAscii(0, "OggS") -> "ogg"
  bytes.matchesAscii(0, "RIFF") && bytes.matchesAscii(8, "WAVE") -> "wav"
  bytes.matchesAscii(0, "FORM") &&
    (bytes.matchesAscii(8, "AIFF") || bytes.matchesAscii(8, "AIFC")) -> "aiff"
  bytes.matchesAscii(0, "ID3") ||
    (bytes.size >= 2 &&
      (bytes[0].toInt() and 0xff) == 0xff &&
      (bytes[1].toInt() and 0xe0) == 0xe0) -> "mp3"
  bytes.matchesAscii(4, "ftyp") -> "m4a"
  bytes.matchesAscii(0, "MAC ") -> "ape"
  bytes.matchesAscii(0, "MPCK") || bytes.matchesAscii(0, "MP+") -> "mpc"
  bytes.matchesAscii(0, "wvpk") -> "wv"
  bytes.matchesAscii(0, "TTA1") -> "tta"
  bytes.matchesAscii(0, "DSD ") -> "dsf"
  bytes.matchesAscii(0, "FRM8") -> "dff"
  else -> null
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
  if (size < prefix.size) return false
  for (index in prefix.indices) {
    if (this[index] != prefix[index]) return false
  }
  return true
}

private fun ByteArray.matchesAscii(offset: Int, value: String): Boolean {
  if (size < offset + value.length) return false
  for (index in value.indices) {
    if ((this[offset + index].toInt() and 0xff) != value[index].code) return false
  }
  return true
}

internal fun encodeSidecarPicture(file: File): String {
  require(file.length() <= MAX_PICTURE_BYTES) { "Sidecar picture exceeds the 32 MiB limit." }
  val format = when (file.extension.lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    else -> "application/octet-stream"
  }
  val encodedLength = 4 * ((file.length() + 2) / 3)
  val capacity = (encodedLength + 64).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
  val result = StringBuilder(capacity)
  result.append("{\"format\":\"").append(format).append("\",\"data\":\"")
  appendBase64(file, result)
  result.append("\"}")
  return result.toString()
}

private const val SIDECAR_CHUNK_SIZE = 3 * 16 * 1024

private fun appendBase64(file: File, target: StringBuilder) {
  val chunk = ByteArray(SIDECAR_CHUNK_SIZE)
  file.inputStream().use { input ->
    while (true) {
      var read = 0
      while (read < chunk.size) {
        val count = input.read(chunk, read, chunk.size - read)
        if (count < 0) break
        read += count
      }
      if (read == 0) break
      target.append(Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP))
      if (read < chunk.size) break
    }
  }
}
