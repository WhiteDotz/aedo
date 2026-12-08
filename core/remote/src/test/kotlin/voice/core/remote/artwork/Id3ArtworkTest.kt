package voice.core.remote.artwork

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class Id3ArtworkTest {

  @Test
  fun `extracts jpeg cover from synthetic id3v23 apic frame`() = runTest {
    val tag = id3v23(
      apicFrame(mime = "image/jpeg", pictureType = 0x03, description = "Cover", image = JPEG),
    )
    val mp3 = tag + ByteArray(64 * 1024) { 0x55 }
    val ranges = mutableListOf<LongRange>()

    val cover = Id3Artwork(recordingSource(mp3, ranges)).cover()

    cover shouldBe JPEG
    // only the 10-byte header and the ID3 tag body are read; audio bytes stay untouched
    ranges.maxOf { it.last } shouldBe (tag.size - 1).toLong()
  }

  @Test
  fun `extracts png cover from id3v24 apic with utf16 description and data length indicator`() = runTest {
    val utf16Desc = byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00, 'A'.code.toByte(), 0x00, 0x00)
    val payload = byteArrayOf(0x01) +
      "image/png".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x00, 0x03) +
      utf16Desc +
      PNG
    val framePayload = synchsafe(payload.size) + payload
    val frame = "APIC".toByteArray(StandardCharsets.ISO_8859_1) +
      synchsafe(framePayload.size) +
      byteArrayOf(0x00, 0x01) +
      framePayload
    val tag = "ID3".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x04, 0x00, 0x00) +
      synchsafe(frame.size) +
      frame

    val cover = Id3Artwork(sliceSource(tag)).cover()

    cover shouldBe PNG
  }

  @Test
  fun `prefers front cover when multiple apic frames are present`() = runTest {
    val backCover = JPEG + "back".toByteArray()
    val frontCover = PNG + "front".toByteArray()
    val tag = id3v23(
      apicFrame(mime = "image/jpeg", pictureType = 0x04, description = "Back", image = backCover),
      apicFrame(mime = "image/png", pictureType = 0x03, description = "Front", image = frontCover),
    )

    val cover = Id3Artwork(sliceSource(tag)).cover()

    cover shouldBe frontCover
  }

  @Test
  fun `decodes tag-wide unsynchronisation in id3v23`() = runTest {
    val rawFrame = apicFrame(mime = "image/jpeg", pictureType = 0x03, description = "", image = JPEG)
    val unsynced = applyUnsync(rawFrame)
    val tag = "ID3".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x03, 0x00, 0x80.toByte()) +
      synchsafe(unsynced.size) +
      unsynced

    val cover = Id3Artwork(sliceSource(tag)).cover()

    cover shouldBe JPEG
  }

  @Test
  fun `skips id3v23 extended header before reading apic`() = runTest {
    val extHeader = int32(6) + ByteArray(6)
    val frame = apicFrame(mime = "image/jpeg", pictureType = 0x03, description = "", image = JPEG)
    val body = extHeader + frame
    val tag = "ID3".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x03, 0x00, 0x40) +
      synchsafe(body.size) +
      body

    val cover = Id3Artwork(sliceSource(tag)).cover()

    cover shouldBe JPEG
  }

  @Test
  fun `extracts cover from id3v22 pic frame`() = runTest {
    val payload = byteArrayOf(0x00) +
      "JPG".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x03, 0x00) +
      JPEG
    val size24 = byteArrayOf(
      ((payload.size ushr 16) and 0xFF).toByte(),
      ((payload.size ushr 8) and 0xFF).toByte(),
      (payload.size and 0xFF).toByte(),
    )
    val frame = "PIC".toByteArray(StandardCharsets.ISO_8859_1) + size24 + payload
    val tag = "ID3".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x02, 0x00, 0x00) +
      synchsafe(frame.size) +
      frame

    val cover = Id3Artwork(sliceSource(tag)).cover()

    cover shouldBe JPEG
  }

  @Test
  fun `ignores url link apic frames and non-id3 files`() = runTest {
    val linkTag = id3v23(
      apicFrame(mime = "-->", pictureType = 0x03, description = "", image = "https://example.com/c.jpg".toByteArray()),
    )

    Id3Artwork(sliceSource(linkTag)).cover().shouldBeNull()
    Id3Artwork(sliceSource("not an id3 file at all".toByteArray())).cover().shouldBeNull()
  }

  @Test
  fun `extracts jpeg cover from real mp3 fixture without reading audio bytes`() = runTest {
    val fixture = javaClass.classLoader!!.getResourceAsStream("sample_with_cover.mp3")!!.use { it.readBytes() }
    val ranges = mutableListOf<LongRange>()

    val cover = Id3Artwork(recordingSource(fixture, ranges)).cover()

    cover?.take(2) shouldBe listOf(0xFF.toByte(), 0xD8.toByte())
    (cover!!.size > 100) shouldBe true
    (ranges.maxOf { it.last } < fixture.size - 1) shouldBe true
  }

  private fun sliceSource(bytes: ByteArray): ByteSource = recordingSource(bytes, mutableListOf())

  private fun recordingSource(
    bytes: ByteArray,
    ranges: MutableList<LongRange>,
  ): ByteSource = ByteSource { offset, length ->
    val start = offset.toInt()
    if (start >= bytes.size) return@ByteSource null
    val end = (start + length).coerceAtMost(bytes.size)
    ranges += start.toLong() until end.toLong()
    bytes.copyOfRange(start, end)
  }

  private fun id3v23(vararg frames: ByteArray): ByteArray {
    val body = frames.reduceOrNull { a, b -> a + b } ?: ByteArray(0)
    return "ID3".toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x03, 0x00, 0x00) +
      synchsafe(body.size) +
      body
  }

  private fun apicFrame(
    mime: String,
    pictureType: Int,
    description: String,
    image: ByteArray,
  ): ByteArray {
    val payload = byteArrayOf(0x00) +
      mime.toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x00, pictureType.toByte()) +
      description.toByteArray(StandardCharsets.ISO_8859_1) +
      byteArrayOf(0x00) +
      image
    return "APIC".toByteArray(StandardCharsets.ISO_8859_1) +
      int32(payload.size) +
      byteArrayOf(0x00, 0x00) +
      payload
  }

  private fun applyUnsync(data: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    for (byte in data) {
      out.write(byte.toInt() and 0xFF)
      if (byte == 0xFF.toByte()) out.write(0x00)
    }
    return out.toByteArray()
  }

  private fun synchsafe(value: Int): ByteArray = byteArrayOf(
    ((value ushr 21) and 0x7F).toByte(),
    ((value ushr 14) and 0x7F).toByte(),
    ((value ushr 7) and 0x7F).toByte(),
    (value and 0x7F).toByte(),
  )

  private fun int32(value: Int): ByteArray = byteArrayOf(
    (value ushr 24).toByte(),
    (value ushr 16).toByte(),
    (value ushr 8).toByte(),
    value.toByte(),
  )

  private companion object {
    val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + "jpeg-art".toByteArray()
    val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + "png-art".toByteArray()
  }
}
