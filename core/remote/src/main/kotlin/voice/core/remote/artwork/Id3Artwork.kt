package voice.core.remote.artwork

import kotlinx.coroutines.CancellationException
import voice.core.logging.api.Logger
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * The artwork an MP3 carries inside its ID3v2 header (`APIC` in v2.3/v2.4, `PIC` in v2.2).
 *
 * Only the 10-byte ID3 header and the tag body (capped at [MAX_TAG_BYTES]) are fetched over HTTP ranges,
 * leaving the audio frames untouched. Nothing here is fatal: a non-ID3 file, a server without range support,
 * or a tag without an embedded image answers null.
 */
internal class Id3Artwork(private val source: ByteSource) {

  suspend fun cover(): ByteArray? = try {
    readTag()
  } catch (e: IOException) {
    Logger.w(e, "ID3 cover not read from the audio file")
    null
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    // a tag this parser does not understand is a missing cover, never a failed refresh
    Logger.w(e, "Unreadable ID3 metadata")
    null
  }

  private suspend fun readTag(): ByteArray? {
    val header = source.read(offset = 0L, length = HEADER_SIZE) ?: return null
    if (header.size < HEADER_SIZE) return null
    if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
      return null
    }
    val majorVersion = header[3].toInt() and 0xFF
    val revision = header[4].toInt() and 0xFF
    if (majorVersion !in 2..4 || revision == 0xFF) return null

    val tagSize = synchsafeInt(header, 6) ?: return null
    if (tagSize <= 0 || tagSize > MAX_TAG_BYTES) return null

    val flags = header[5].toInt() and 0xFF
    val tagUnsync = (flags and FLAG_UNSYNC) != 0
    val hasExtendedHeader = (flags and FLAG_EXTENDED_HEADER) != 0

    val rawBody = source.read(offset = HEADER_SIZE.toLong(), length = tagSize) ?: return null
    val body = if (tagUnsync && majorVersion < 4) removeUnsync(rawBody) else rawBody

    var offset = 0
    if (hasExtendedHeader && majorVersion >= 3) {
      val skip = extendedHeaderSize(body, majorVersion) ?: return null
      offset += skip
    }

    return findPicture(body, offset, majorVersion, tagUnsync)
  }

  private fun extendedHeaderSize(
    body: ByteArray,
    majorVersion: Int,
  ): Int? {
    if (body.size < 4) return null
    val size = if (majorVersion == 4) {
      synchsafeInt(body, 0) ?: return null
    } else {
      val declared = unsignedInt(body, 0)
      if (declared < 0) return null
      declared + 4
    }
    return size.takeIf { it in 4..body.size }
  }

  private fun findPicture(
    body: ByteArray,
    startOffset: Int,
    majorVersion: Int,
    tagUnsync: Boolean,
  ): ByteArray? {
    var offset = startOffset
    var fallback: ByteArray? = null

    if (majorVersion == 2) {
      while (offset + V22_FRAME_HEADER_SIZE <= body.size) {
        if (body[offset] == 0.toByte()) break
        val id = String(body, offset, 3, StandardCharsets.ISO_8859_1)
        val size = ((body[offset + 3].toInt() and 0xFF) shl 16) or
          ((body[offset + 4].toInt() and 0xFF) shl 8) or
          (body[offset + 5].toInt() and 0xFF)
        offset += V22_FRAME_HEADER_SIZE
        if (size <= 0 || offset + size > body.size) break
        if (id == FRAME_PIC) {
          val picture = parsePicFrame(body.copyOfRange(offset, offset + size))
          if (picture != null) {
            if (picture.type == PICTURE_TYPE_FRONT_COVER) return picture.bytes
            if (fallback == null) fallback = picture.bytes
          }
        }
        offset += size
      }
      return fallback
    }

    while (offset + FRAME_HEADER_SIZE <= body.size) {
      if (body[offset] == 0.toByte()) break
      val id = String(body, offset, 4, StandardCharsets.ISO_8859_1)
      val size = frameSize(body, offset + 4, majorVersion) ?: break
      val flagsLow = body[offset + 9].toInt() and 0xFF
      offset += FRAME_HEADER_SIZE
      if (size <= 0 || offset + size > body.size) break
      if (id == FRAME_APIC) {
        val frameData = extractV23OrV24FrameData(
          body = body,
          offset = offset,
          size = size,
          majorVersion = majorVersion,
          flagsLow = flagsLow,
          tagUnsync = tagUnsync,
        )
        val picture = frameData?.let(::parseApicFrame)
        if (picture != null) {
          if (picture.type == PICTURE_TYPE_FRONT_COVER) return picture.bytes
          if (fallback == null) fallback = picture.bytes
        }
      }
      offset += size
    }
    return fallback
  }

  private fun frameSize(
    body: ByteArray,
    offset: Int,
    majorVersion: Int,
  ): Int? {
    if (majorVersion == 4) {
      // Some encoders write non-synchsafe frame sizes in v2.4; fall back when bit 7 is set.
      return synchsafeInt(body, offset) ?: unsignedInt(body, offset).takeIf { it > 0 }
    }
    return unsignedInt(body, offset).takeIf { it > 0 }
  }

  private fun extractV23OrV24FrameData(
    body: ByteArray,
    offset: Int,
    size: Int,
    majorVersion: Int,
    flagsLow: Int,
    tagUnsync: Boolean,
  ): ByteArray? {
    var dataStart = offset
    val end = offset + size
    if (majorVersion == 4) {
      if ((flagsLow and V24_FLAG_COMPRESSED) != 0 || (flagsLow and V24_FLAG_ENCRYPTED) != 0) return null
      if ((flagsLow and V24_FLAG_GROUPING) != 0) dataStart += 1
      if ((flagsLow and V24_FLAG_DATA_LENGTH) != 0) dataStart += 4
      if (dataStart >= end) return null
      val slice = body.copyOfRange(dataStart, end)
      val frameUnsync = (flagsLow and V24_FLAG_UNSYNC) != 0
      return if (tagUnsync || frameUnsync) removeUnsync(slice) else slice
    }
    if ((flagsLow and V23_FLAG_COMPRESSED) != 0 || (flagsLow and V23_FLAG_ENCRYPTED) != 0) return null
    if ((flagsLow and V23_FLAG_GROUPING) != 0) dataStart += 1
    if (dataStart >= end) return null
    return body.copyOfRange(dataStart, end)
  }

  private fun parseApicFrame(data: ByteArray): Picture? {
    if (data.size < 4) return null
    val encoding = data[0].toInt() and 0xFF
    val mimeEnd = indexOfZero(data, 1)
    if (mimeEnd < 0 || mimeEnd + 2 >= data.size) return null
    val mime = String(data, 1, mimeEnd - 1, StandardCharsets.ISO_8859_1)
    if (mime == URL_LINK_MIME) return null

    val pictureType = data[mimeEnd + 1].toInt() and 0xFF
    val imageStart = skipTerminatedString(data, mimeEnd + 2, encoding) ?: return null
    if (imageStart >= data.size) return null
    val bytes = data.copyOfRange(imageStart, data.size)
    return if (looksLikeImage(bytes)) Picture(pictureType, bytes) else null
  }

  private fun parsePicFrame(data: ByteArray): Picture? {
    // v2.2 PIC: encoding (1) + format (3) + pictureType (1) + description (terminated) + image bytes
    if (data.size < 6) return null
    val encoding = data[0].toInt() and 0xFF
    val format = String(data, 1, 3, StandardCharsets.ISO_8859_1)
    if (format == URL_LINK_MIME) return null
    val pictureType = data[4].toInt() and 0xFF
    val imageStart = skipTerminatedString(data, 5, encoding) ?: return null
    if (imageStart >= data.size) return null
    val bytes = data.copyOfRange(imageStart, data.size)
    return if (looksLikeImage(bytes)) Picture(pictureType, bytes) else null
  }

  private fun skipTerminatedString(
    data: ByteArray,
    start: Int,
    encoding: Int,
  ): Int? {
    val twoByteTerminator = encoding == ENCODING_UTF16_BOM || encoding == ENCODING_UTF16_BE
    if (!twoByteTerminator) {
      val end = indexOfZero(data, start)
      return if (end >= 0) end + 1 else null
    }
    var i = start
    while (i + 1 < data.size) {
      if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
        return i + 2
      }
      i += 2
    }
    return null
  }

  private fun indexOfZero(
    data: ByteArray,
    start: Int,
  ): Int {
    for (i in start until data.size) {
      if (data[i] == 0.toByte()) return i
    }
    return -1
  }

  private fun removeUnsync(data: ByteArray): ByteArray {
    val out = ByteArray(data.size)
    var write = 0
    var i = 0
    while (i < data.size) {
      val b = data[i]
      out[write++] = b
      if (b == 0xFF.toByte() && i + 1 < data.size && data[i + 1] == 0x00.toByte()) {
        i += 2
      } else {
        i += 1
      }
    }
    return if (write == data.size) out else out.copyOf(write)
  }

  private fun looksLikeImage(bytes: ByteArray): Boolean = bytes.startsWith(0xFF, 0xD8) ||
    bytes.startsWith(0x89, 0x50, 0x4E, 0x47) ||
    bytes.startsWith(0x52, 0x49, 0x46, 0x46)

  private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
    size >= prefix.size && prefix.withIndex().all { (index, byte) -> this[index] == byte.toByte() }

  private class Picture(
    val type: Int,
    val bytes: ByteArray,
  )

  private companion object {
    const val HEADER_SIZE = 10
    const val FRAME_HEADER_SIZE = 10
    const val V22_FRAME_HEADER_SIZE = 6
    const val MAX_TAG_BYTES = 8 * 1024 * 1024

    const val FLAG_UNSYNC = 0x80
    const val FLAG_EXTENDED_HEADER = 0x40

    const val V23_FLAG_COMPRESSED = 0x80
    const val V23_FLAG_ENCRYPTED = 0x40
    const val V23_FLAG_GROUPING = 0x20

    const val V24_FLAG_GROUPING = 0x40
    const val V24_FLAG_COMPRESSED = 0x08
    const val V24_FLAG_ENCRYPTED = 0x04
    const val V24_FLAG_UNSYNC = 0x02
    const val V24_FLAG_DATA_LENGTH = 0x01

    const val ENCODING_UTF16_BOM = 1
    const val ENCODING_UTF16_BE = 2

    const val PICTURE_TYPE_FRONT_COVER = 0x03
    const val FRAME_APIC = "APIC"
    const val FRAME_PIC = "PIC"
    const val URL_LINK_MIME = "-->"

    fun synchsafeInt(
      buffer: ByteArray,
      offset: Int,
    ): Int? {
      val b0 = buffer[offset].toInt() and 0xFF
      val b1 = buffer[offset + 1].toInt() and 0xFF
      val b2 = buffer[offset + 2].toInt() and 0xFF
      val b3 = buffer[offset + 3].toInt() and 0xFF
      if ((b0 or b1 or b2 or b3) and 0x80 != 0) return null
      return (b0 shl 21) or (b1 shl 14) or (b2 shl 7) or b3
    }

    fun unsignedInt(
      buffer: ByteArray,
      offset: Int,
    ): Int = ((buffer[offset].toInt() and 0xFF) shl 24) or
      ((buffer[offset + 1].toInt() and 0xFF) shl 16) or
      ((buffer[offset + 2].toInt() and 0xFF) shl 8) or
      (buffer[offset + 3].toInt() and 0xFF)
  }
}
