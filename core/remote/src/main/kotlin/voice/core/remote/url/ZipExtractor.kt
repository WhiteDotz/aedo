package voice.core.remote.url

import voice.core.data.isSupportedAudioFileName
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Unpacks the audio files and images of a zip flat into one folder; everything else, hidden or traversing, is dropped. */
public object ZipExtractor {

  public const val MAX_ENTRIES: Int = 2_000
  public const val MAX_TOTAL_BYTES: Long = 2L * 1024 * 1024 * 1024
  public const val MAX_COMPRESSION_RATIO: Double = 100.0

  private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

  public fun extractAudio(
    zip: File,
    into: File,
    maxEntries: Int = MAX_ENTRIES,
    maxTotalBytes: Long = MAX_TOTAL_BYTES,
    maxCompressionRatio: Double = MAX_COMPRESSION_RATIO,
  ): List<File> {
    require(maxEntries > 0 && maxTotalBytes > 0 && maxCompressionRatio > 0.0)
    into.mkdirs()
    val written = mutableListOf<File>()
    try {
      ZipFile(zip).use { file ->
        val entries = mutableListOf<ZipEntry>()
        val enumeration = file.entries()
        var scanned = 0
        while (enumeration.hasMoreElements()) {
          val entry = enumeration.nextElement()
          scanned++
          if (scanned > maxEntries) throw ZipLimitException("Too many entries in zip")
          if (!entry.isWanted()) continue
          if (entry.size > maxTotalBytes) throw ZipLimitException("Zip entry is too large")
          if (entry.size > 0 && entry.compressedSize >= 0) {
            val compressed = maxOf(entry.compressedSize, 1L)
            if (entry.size.toDouble() > compressed.toDouble() * maxCompressionRatio) {
              throw ZipLimitException("Zip compression ratio is too high")
            }
          }
          entries += entry
        }
        val perName = entries.groupingBy { it.flatName() }.eachCount()
        var total = 0L
        entries.forEach { entry ->
          val flat = entry.flatName()
          val parent = entry.name.substringBeforeLast('/', "").substringAfterLast('/')
          // two discs with the same track names must not overwrite each other
          val name = if (perName.getValue(flat) > 1 && parent.isNotEmpty()) "$parent - $flat" else flat
          val target = File(into, name)
          written += target
          file.getInputStream(entry).use { input ->
            target.outputStream().use { output ->
              val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
              while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxTotalBytes) throw ZipLimitException("Zip contents exceed the size limit")
                output.write(buffer, 0, read)
              }
            }
          }
        }
      }
    } catch (e: Throwable) {
      written.forEach { it.delete() }
      throw e
    }
    return written
  }

  private fun ZipEntry.flatName(): String = name.substringAfterLast('/')

  private fun ZipEntry.isWanted(): Boolean {
    if (isDirectory || name.contains("..")) return false
    val flat = flatName()
    val extension = flat.substringAfterLast('.', "").lowercase()
    return !flat.startsWith(".") && (isSupportedAudioFileName(flat) || extension in imageExtensions)
  }
}

public class ZipLimitException(message: String) : IOException(message)
