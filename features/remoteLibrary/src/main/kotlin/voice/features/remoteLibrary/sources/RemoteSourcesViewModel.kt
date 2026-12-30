package voice.features.remoteLibrary.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

sealed interface SourceRefreshState {
  data object Idle : SourceRefreshState

  data object Refreshing : SourceRefreshState

  data class Done(val books: Int) : SourceRefreshState

  data class Error(val result: RefreshResult) : SourceRefreshState
}

sealed interface RemoteSourcesNotice {
  data class ImportQueued(val url: String) : RemoteSourcesNotice

  data class Refreshed(val books: Int) : RemoteSourcesNotice

  data class RefreshFailed(val result: RefreshResult) : RemoteSourcesNotice
}

data class RemoteSourceItem(
  val source: RemoteSource,
  val status: SyncStatus?,
  val refreshState: SourceRefreshState = SourceRefreshState.Idle,
)

data class RemoteSourcesViewState(
  val items: List<RemoteSourceItem> = emptyList(),
  val profile: String? = null,
  val onlyUnmetered: Boolean = true,
  val notice: RemoteSourcesNotice? = null,
  /** Source ids whose deletion is in flight; their row stays disabled until it finishes. */
  val deleting: Set<String> = emptySet(),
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

  private val _refreshStates = MutableStateFlow<Map<String, SourceRefreshState>>(emptyMap())
  val refreshStates: StateFlow<Map<String, SourceRefreshState>> = _refreshStates.asStateFlow()

  private val _notice = MutableStateFlow<RemoteSourcesNotice?>(null)
  val notice: StateFlow<RemoteSourcesNotice?> = _notice.asStateFlow()

  private val _deleting = MutableStateFlow<Set<String>>(emptySet())
  val deleting: StateFlow<Set<String>> = _deleting.asStateFlow()

  @Composable
  fun viewState(): RemoteSourcesViewState {
    val state by remember {
      combine(
        sources.flow(),
        folderSync.status,
        profileStore.data,
        onlyUnmeteredStore.data,
        _refreshStates,
      ) { sources, status, profile, onlyUnmetered, refreshed ->
        RemoteSourcesViewState(
          items = sources.map { source ->
            RemoteSourceItem(
              source = source,
              status = profile?.let { status[SyncScope.Remote(source.id, it)] },
              refreshState = refreshed[source.id] ?: SourceRefreshState.Idle,
            )
          },
          profile = profile,
          onlyUnmetered = onlyUnmetered,
        )
      }
    }.collectAsState(initial = RemoteSourcesViewState())
    val shown by _notice.collectAsState()
    val deleting by _deleting.collectAsState()
    return state.copy(notice = shown, deleting = deleting)
  }

  fun refresh(sourceId: String) {
    if (_refreshStates.value[sourceId] is SourceRefreshState.Refreshing) return
    _refreshStates.update { it + (sourceId to SourceRefreshState.Refreshing) }
    scope.launch {
      val outcome = try {
        refresher.refresh(sourceId)
      } catch (e: CancellationException) {
        _refreshStates.update { it - sourceId }
        throw e
      } catch (e: Exception) {
        RefreshResult.Unreachable(e.message ?: e.javaClass.simpleName)
      }
      val nextState = when (outcome) {
        is RefreshResult.Ok -> SourceRefreshState.Done(outcome.books)
        RefreshResult.Unauthorized,
        is RefreshResult.Unreachable,
        -> SourceRefreshState.Error(outcome)
      }
      _refreshStates.update { it + (sourceId to nextState) }
      _notice.value = when (outcome) {
        is RefreshResult.Ok -> RemoteSourcesNotice.Refreshed(outcome.books)
        RefreshResult.Unauthorized,
        is RefreshResult.Unreachable,
        -> RemoteSourcesNotice.RefreshFailed(outcome)
      }
    }
  }

  fun syncNow() = folderSync.requestSync()

  fun delete(sourceId: String) {
    if (sourceId in _deleting.value) return
    _deleting.update { it + sourceId }
    scope.launch {
      try {
        credentials.clear(sourceId)
        sources.delete(sourceId)
      } finally {
        _deleting.update { it - sourceId }
      }
    }
  }

  fun setOnlyUnmetered(enabled: Boolean) {
    scope.launch { onlyUnmeteredStore.updateData { enabled } }
  }

  fun importUrl(url: String) {
    scope.launch {
      val trimmed = url.trim()
      scheduler.enqueueUrl(trimmed)
      _notice.value = RemoteSourcesNotice.ImportQueued(trimmed)
    }
  }

  fun noticeShown() {
    _notice.value = null
  }

  fun addServer() = navigator.goTo(Destination.AddRemoteSource(Origin.Default))

  fun openProfile(sourceId: String) = navigator.goTo(Destination.ProfilePicker(sourceId, Origin.Default))

  fun close() = navigator.goBack()
}
