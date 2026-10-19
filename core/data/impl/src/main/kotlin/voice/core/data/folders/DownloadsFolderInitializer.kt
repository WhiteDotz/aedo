package voice.core.data.folders

import android.app.Application
import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import voice.core.initializer.AppInitializer

/** Registers the download root as a [FolderType.Downloads] library folder; adding is idempotent. */
@ContributesIntoSet(AppScope::class)
@Inject
public class DownloadsFolderInitializer(
  private val downloadsRoot: DownloadsRoot,
  private val audiobookFolders: AudiobookFolders,
) : AppInitializer {

  override fun onAppStart(application: Application) {
    val dir = downloadsRoot.ensureExists()
    audiobookFolders.add(dir.toUri(), FolderType.Downloads)
  }
}
