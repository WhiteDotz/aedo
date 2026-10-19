package voice.features.remoteLibrary.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.common.RetainedViewModel
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.store.DownloadsOnlyUnmeteredStore
import voice.core.data.store.ProfileStore
import voice.core.foldersync.FolderSync
import voice.core.foldersync.SyncScope
import voice.core.foldersync.SyncStatus
import voice.core.remote.RefreshResult
import voice.core.remote.RemoteCredentials
import voice.core.remote.RemoteLibraryRefresher
import voice.core.remote.download.DownloadScheduler
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

data class RemoteSourceItem(
  val source: RemoteSource,
  val status: SyncStatus?,
  val lastRefresh: RefreshResult?,
)

data class RemoteSourcesViewState(
  val items: List<RemoteSourceItem> = emptyList(),
  val profile: String? = null,
  val onlyUnmetered: Boolean = true,
  val message: String? = null,
)

@Inject
class RemoteSourcesViewModel(
  private val sources: RemoteSourceRepo,
  private val credentials: RemoteCredentials,
  private val refresher: RemoteLibraryRefresher,
  private val scheduler: DownloadScheduler,
  private val folderSync: FolderSync,
  @ProfileStore
  private val profileStore: DataStore<String?>,
  @DownloadsOnlyUnmeteredStore
  private val onlyUnmeteredStore: DataStore<Boolean>,
  private val navigator: Navigator,
  dispatcherProvider: DispatcherProvider,
) : RetainedViewModel(MainScope(dispatcherProvider)) {

  private val refreshResults = MutableStateFlow<Map<String, RefreshResult>>(emptyMap())
  private val message = MutableStateFlow<String?>(null)

  @Composable
  fun viewState(): RemoteSourcesViewState {
    val state by remember {
      combine(
        sources.flow(),
        folderSync.status,
        profileStore.data,
        onlyUnmeteredStore.data,
        refreshResults,
      ) { sources, status, profile, onlyUnmetered, refreshed ->
        RemoteSourcesViewState(
          items = sources.map { source ->
            RemoteSourceItem(
              source = source,
              status = profile?.let { status[SyncScope.Remote(source.id, it)] },
              lastRefresh = refreshed[source.id],
            )
          },
          profile = profile,
          onlyUnmetered = onlyUnmetered,
        )
      }
    }.collectAsState(initial = RemoteSourcesViewState())
    val shown by message.collectAsState()
    return state.copy(message = shown)
  }

  fun refresh(sourceId: String) {
    scope.launch { refreshResults.update { it + (sourceId to refresher.refresh(sourceId)) } }
  }

  fun syncNow() = folderSync.requestSync()

  fun delete(sourceId: String) {
    scope.launch {
      credentials.clear(sourceId)
      sources.delete(sourceId)
    }
  }

  fun setOnlyUnmetered(enabled: Boolean) {
    scope.launch { onlyUnmeteredStore.updateData { enabled } }
  }

  fun importUrl(url: String) {
    scope.launch {
      scheduler.enqueueUrl(url.trim())
      message.value = url.trim()
    }
  }

  fun messageShown() {
    message.value = null
  }

  fun addServer() = navigator.goTo(Destination.AddRemoteSource(Origin.Default))

  fun openProfile(sourceId: String) = navigator.goTo(Destination.ProfilePicker(sourceId, Origin.Default))

  fun close() = navigator.goBack()
}
