package com.musicmetadata

import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

internal object CharsetCodec {
  const val MAX_INPUT_BYTES = 32L * 1024 * 1024

  fun decode(bytes: ByteArray): String {
    require(bytes.size.toLong() <= MAX_INPUT_BYTES) { "Input exceeds the 32 MiB limit" }
    val detector = UniversalDetector()
    try {
      detector.handleData(bytes, 0, bytes.size)
      detector.dataEnd()
      val charset = detector.detectedCharset?.let { charsetName ->
        try {
          Charset.forName(charsetName)
        } catch (_: Exception) {
          null
        }
      } ?: StandardCharsets.UTF_8
      return String(bytes, charset)
    } finally {
      detector.reset()
    }
  }

  fun decode(file: File): String {
    require(file.length() <= MAX_INPUT_BYTES) { "Input exceeds the 32 MiB limit" }
    return decode(file.readBytes())
  }
}
