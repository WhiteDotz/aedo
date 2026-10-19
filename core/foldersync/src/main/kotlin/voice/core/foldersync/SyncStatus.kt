package voice.core.foldersync

import java.time.Instant

/** What the listener sees in Settings: when a scope last synced, and whether the last attempt is still owed. */
data class SyncStatus(
  val scope: SyncScope,
  val lastSuccessAt: Instant?,
  val lastError: String?,
  val pending: Boolean,
)
