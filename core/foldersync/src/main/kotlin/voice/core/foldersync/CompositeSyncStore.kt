package voice.core.foldersync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

@ContributesBinding(AppScope::class)
@Inject
class CompositeSyncStore(
  private val saf: SafSyncStore,
  private val webDav: WebDavSyncStore,
) : SyncStore {

  override suspend fun canWrite(scope: SyncScope): Boolean = when (scope) {
    is SyncScope.Folder -> saf.canWrite(scope.uri)
    is SyncScope.Remote -> true
  }

  override suspend fun read(scope: SyncScope): Map<String, SyncFile>? = when (scope) {
    is SyncScope.Folder -> saf.read(scope.uri)
    is SyncScope.Remote -> webDav.read(scope)
  }

  override suspend fun write(
    scope: SyncScope,
    name: String,
    file: SyncFile,
  ) = when (scope) {
    is SyncScope.Folder -> saf.write(scope.uri, name, file)
    is SyncScope.Remote -> webDav.write(scope, name, file)
  }
}
