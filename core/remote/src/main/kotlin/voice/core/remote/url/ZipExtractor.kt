package voice.core.remote.url

import voice.core.data.isSupportedAudioFileName
import java.io.File
import java.util.zip.ZipInputStream

/** Unpacks the audio files and images of a zip flat into one folder; everything else, hidden or traversing, is dropped. */
public object ZipExtractor {

  private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

  public fun extractAudio(
    zip: File,
    into: File,
  ): List<File> {
    into.mkdirs()
    val written = mutableListOf<File>()
    ZipInputStream(zip.inputStream().buffered()).use { input ->
      while (true) {
        val entry = input.nextEntry ?: break
        if (entry.isDirectory || entry.name.contains("..")) continue
        val name = entry.name.substringAfterLast('/')
        val extension = name.substringAfterLast('.', "").lowercase()
        if (name.startsWith(".") || !(isSupportedAudioFileName(name) || extension in imageExtensions)) continue
        val target = File(into, name)
        target.outputStream().use { input.copyTo(it) }
        written += target
      }
    }
    return written
  }
}
