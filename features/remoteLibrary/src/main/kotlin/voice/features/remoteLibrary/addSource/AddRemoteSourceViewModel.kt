package voice.features.remoteLibrary.addSource

import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.common.RetainedViewModel
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.RemoteCredentials
import voice.core.remote.RemoteLibraryRefresher
import voice.core.remote.libraryUrl
import voice.core.remote.webdav.ProbeResult
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin
import java.time.Instant
import java.util.UUID

@AssistedInject
class AddRemoteSourceViewModel(
  private val client: WebDavClient,
  private val sources: RemoteSourceRepo,
  private val credentials: RemoteCredentials,
  private val refresher: RemoteLibraryRefresher,
  private val navigator: Navigator,
  @Assisted
  private val origin: Origin,
  dispatcherProvider: DispatcherProvider,
) : RetainedViewModel(MainScope(dispatcherProvider)) {

  private val _state = MutableStateFlow(AddRemoteSourceViewState())
  val state: StateFlow<AddRemoteSourceViewState> = _state.asStateFlow()

  fun onUrlChange(value: String) = _state.update { it.copy(url = value, probe = null, invalidUrl = false) }

  fun onUsernameChange(value: String) = _state.update { it.copy(username = value, probe = null) }

  fun onPasswordChange(value: String) = _state.update { it.copy(password = value, probe = null) }

  fun probe() {
    val base = normalizedBase() ?: run {
      _state.update { it.copy(invalidUrl = true, probe = null) }
      return
    }
    scope.launch {
      _state.update { it.copy(probing = true, probe = null) }
      val result = client.probe(draft(base).libraryUrl(), credentialsOrNull())
      _state.update { it.copy(probing = false, probe = result) }
    }
  }

  fun save() {
    val current = _state.value
    if (!current.canSave) return
    val base = normalizedBase() ?: return
    scope.launch {
      _state.update { it.copy(saving = true) }
      val source = draft(base)
      val username = current.username.trim()
      if (username.isNotEmpty()) credentials.set(source.id, username, current.password)
      sources.put(source)
      refresher.refresh(source.id)
      navigator.goTo(Destination.ProfilePicker(source.id, origin))
    }
  }

  fun back() = navigator.goBack()

  private fun credentialsOrNull(): WebDavCredentials? {
    val username = _state.value.username.trim()
    return if (username.isEmpty()) null else WebDavCredentials(username, _state.value.password)
  }

  private fun draft(base: HttpUrl) = RemoteSource(
    id = draftId,
    label = base.host,
    baseUrl = base.toString(),
    username = _state.value.username.trim().ifEmpty { null },
    addedAt = Instant.now(),
  )

  private val draftId = UUID.randomUUID().toString()

  /** `100.123.45.30:5010` → `http://100.123.45.30:5010/`; anything OkHttp can't parse is invalid. */
  private fun normalizedBase(): HttpUrl? {
    val typed = _state.value.url.trim()
    if (typed.isEmpty()) return null
    val withScheme = if (typed.contains("://")) typed else "http://$typed"
    val url = withScheme.toHttpUrlOrNull() ?: return null
    return url.newBuilder().query(null).fragment(null).build()
  }

  @AssistedFactory
  interface Factory {
    fun create(origin: Origin): AddRemoteSourceViewModel
  }
}
