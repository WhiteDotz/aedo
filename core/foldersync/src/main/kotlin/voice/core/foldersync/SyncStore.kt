package voice.core.foldersync

/** Reads and writes the sidecar files of a [SyncScope]. */
interface SyncStore {
  suspend fun canWrite(scope: SyncScope): Boolean

  /** Every device's file by name; an empty map when there are none yet, null when the scope can't be reached. */
  @IgnorableReturnValue
  suspend fun read(scope: SyncScope): Map<String, SyncFile>?

  /** Writes this device's file; throws [java.io.IOException] when it can't. */
  suspend fun write(
    scope: SyncScope,
    name: String,
    file: SyncFile,
  )
}
