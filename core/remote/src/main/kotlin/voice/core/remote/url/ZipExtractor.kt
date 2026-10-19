package voice.core.remote.url

import voice.core.data.isSupportedAudioFileName
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Unpacks the audio files and images of a zip flat into one folder; everything else, hidden or traversing, is dropped. */
public object ZipExtractor {

  private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

  public fun extractAudio(
    zip: File,
    into: File,
  ): List<File> {
    into.mkdirs()
    val written = mutableListOf<File>()
    ZipFile(zip).use { file ->
      val entries = file.entries().toList().filter { it.isWanted() }
      val perName = entries.groupingBy { it.flatName() }.eachCount()
      entries.forEach { entry ->
        val flat = entry.flatName()
        val parent = entry.name.substringBeforeLast('/', "").substringAfterLast('/')
        // two discs with the same track names must not overwrite each other
        val name = if (perName.getValue(flat) > 1 && parent.isNotEmpty()) "$parent - $flat" else flat
        val target = File(into, name)
        file.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
        written += target
      }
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
