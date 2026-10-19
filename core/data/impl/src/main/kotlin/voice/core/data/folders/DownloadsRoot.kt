package voice.core.data.folders

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File

/**
 * Where downloaded books live: `<app external files>/library/<source id>/<book>`. Downloaded files keep the
 * server's name and size so their sync key matches the copy on every other device.
 */
@SingleIn(AppScope::class)
@Inject
public class DownloadsRoot(context: Context) {

  /** The app-specific folder on shared storage: visible over USB, excluded from auto backup, gone with the app. */
  public val dir: File = File(context.getExternalFilesDirs(null).firstOrNull() ?: context.filesDir, "library")

  public fun sourceDir(sourceId: String): File = File(dir, sourceId)

  public fun urlsDir(): File = File(dir, "urls")

  public fun ensureExists(): File = dir.also { it.mkdirs() }
}
