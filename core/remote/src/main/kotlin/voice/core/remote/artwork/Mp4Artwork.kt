package voice.core.remote.artwork

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import voice.core.logging.api.Logger
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import java.io.IOException
import java.nio.charset.StandardCharsets

/** Random access to a remote file, one byte range at a time. */
internal fun interface ByteSource {
  /** Up to [length] bytes from [offset], or null when the server won't serve that range. */
  suspend fun read(
    offset: Long,
    length: Int,
  ): ByteArray?
}

/**
 * The artwork an audiobook carries inside its own container. A server that only has the audio has no sibling
 * image to list, so the cover lives in the MP4 metadata (`moov/udta/meta/ilst/covr`); reading it costs a few
 * ranges instead of the whole file.
 *
 * Nothing here is fatal: a file that is not an MP4, a server without range support or a book without artwork
 * answers null, and the library keeps its default figure.
 */
internal class Mp4Artwork(private val source: ByteSource) {

  suspend fun cover(): ByteArray? = try {
    moov()?.let { coverIn(it) }
  } catch (e: IOException) {
    Logger.w(e, "Cover not read from the audio file")
    null
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    // a container this parser does not understand is a missing cover, never a failed refresh
    Logger.w(e, "Unreadable MP4 metadata")
    null
  }

  private suspend fun moov(): Box? {
    var offset = 0L
    repeat(MAX_TOP_LEVEL_BOXES) {
      val box = box(offset) ?: return null
      if (box.type == MOOV) return box
      if (box.size <= 0) return null
      offset = box.offset + box.size
    }
    return null
  }

  private suspend fun coverIn(moov: Box): ByteArray? {
    val end = moov.offset + moov.size
    var offset = moov.payloadStart
    repeat(MAX_TOP_LEVEL_BOXES) {
      if (offset >= end) return null
      val box = box(offset) ?: return null
      if (box.type == UDTA) {
        // the metadata block is small next to the sample tables, but a cap keeps a hostile file from filling RAM
        val length = (box.size - box.headerSize).coerceAtMost(MAX_UDTA_BYTES).toInt()
        val payload = source.read(box.payloadStart, length) ?: return null
        return coverInUdta(payload)
      }
      if (box.size <= 0) return null
      offset = box.offset + box.size
    }
    return null
  }

  private fun coverInUdta(udta: ByteArray): ByteArray? {
    val meta = child(udta, META) ?: return null
    val ilst = child(meta, ILST) ?: return null
    val covr = child(ilst, COVR) ?: return null
    val data = child(covr, DATA) ?: return null
    // `data` opens with the image type and a locale before the bytes themselves
    if (data.size <= DATA_PREFIX) return null
    return data.copyOfRange(DATA_PREFIX, data.size)
  }

  /** The payload of the first child of [type]; `meta` is a full box, so its version and flags are dropped. */
  private fun child(
    buffer: ByteArray,
    type: String,
  ): ByteArray? {
    var offset = 0
    while (offset + HEADER_SIZE <= buffer.size) {
      val size = unsignedInt(buffer, offset)
      if (size < HEADER_SIZE || offset + size > buffer.size) return null
      val name = String(buffer, offset + 4, 4, StandardCharsets.ISO_8859_1)
      if (name == type) {
        val start = if (type == META) offset + HEADER_SIZE + FULL_BOX_HEADER_SIZE else offset + HEADER_SIZE
        if (start > offset + size) return null
        return buffer.copyOfRange(start, offset + size)
      }
      offset += size
    }
    return null
  }

  private suspend fun box(offset: Long): Box? {
    val header = source.read(offset, HEADER_SIZE) ?: return null
    if (header.size < HEADER_SIZE) return null
    var size = unsignedInt(header, 0).toLong()
    val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
    var headerSize = HEADER_SIZE
    if (size == 1L) {
      val extended = source.read(offset + HEADER_SIZE, HEADER_SIZE) ?: return null
      if (extended.size < HEADER_SIZE) return null
      size = unsignedLong(extended, 0)
      headerSize = LONG_HEADER_SIZE
    }
    if (size != 0L && size < headerSize) return null
    // a box that claims to run to the end of the file has no size to step over: give up rather than guess
    if (size == 0L) return null
    return Box(offset, size, headerSize, type)
  }

  private data class Box(
    val offset: Long,
    val size: Long,
    val headerSize: Int,
    val type: String,
  ) {
    val payloadStart: Long get() = offset + headerSize
  }

  private companion object {
    const val HEADER_SIZE = 8
    const val LONG_HEADER_SIZE = 16
    const val FULL_BOX_HEADER_SIZE = 4
    const val DATA_PREFIX = 8
    const val MAX_TOP_LEVEL_BOXES = 64
    const val MAX_UDTA_BYTES = 8L * 1024 * 1024
    const val MOOV = "moov"
    const val UDTA = "udta"
    const val META = "meta"
    const val ILST = "ilst"
    const val COVR = "covr"
    const val DATA = "data"

    fun unsignedInt(
      buffer: ByteArray,
      offset: Int,
    ): Int = ((buffer[offset].toInt() and 0xFF) shl 24) or
      ((buffer[offset + 1].toInt() and 0xFF) shl 16) or
      ((buffer[offset + 2].toInt() and 0xFF) shl 8) or
      (buffer[offset + 3].toInt() and 0xFF)

    fun unsignedLong(
      buffer: ByteArray,
      offset: Int,
    ): Long = (unsignedInt(buffer, offset).toLong() shl 32) or unsignedInt(buffer, offset + 4).toLong()
  }
}

/** Range reads over WebDAV, sharing the credential and the client the rest of the source uses. */
internal class WebDavByteSource(
  private val client: WebDavClient,
  private val url: HttpUrl,
  private val credentials: WebDavCredentials?,
  private val onReadFailure: () -> Unit = {},
) : ByteSource {

  override suspend fun read(
    offset: Long,
    length: Int,
  ): ByteArray? = withContext(Dispatchers.IO) {
    if (length <= 0) return@withContext ByteArray(0)
    try {
      client.getRange(url, credentials, from = offset, to = offset + length - 1).use { response ->
        // a server that ignores the range answers the whole file from byte zero: reading it to reach the end of a
        // one gigabyte book is exactly the download this feature avoids
        if (offset > 0 && response.code != 206) return@withContext null
        val bytes = ByteArray(length)
        var read = 0
        response.body.byteStream().use { input ->
          while (read < length) {
            val chunk = input.read(bytes, read, length - read)
            if (chunk < 0) break
            read += chunk
          }
        }
        if (read == 0) null else bytes.copyOf(read)
      }
    } catch (e: IOException) {
      onReadFailure()
      throw e
    }
  }
}
