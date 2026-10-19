package voice.core.foldersync

import android.net.Uri

/** Where one set of sidecars lives: a SAF library folder (`.voice/` inside it) or a profile on a remote source. */
sealed interface SyncScope {
  data class Folder(val uri: Uri) : SyncScope

  data class Remote(
    val sourceId: String,
    val profile: String,
  ) : SyncScope
}
