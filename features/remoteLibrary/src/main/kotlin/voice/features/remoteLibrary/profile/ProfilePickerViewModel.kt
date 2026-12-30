package voice.features.remoteLibrary.profile

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.common.RetainedViewModel
import voice.core.data.store.ProfileStore
import voice.core.foldersync.FolderSync
import voice.core.foldersync.ProfileDirectory
import voice.core.logging.api.Logger
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin
import java.io.IOException

data class ProfilePickerViewState(
  val profiles: List<String> = emptyList(),
  val current: String? = null,
  val loading: Boolean = true,
  val error: Boolean = false,
  val invalidName: Boolean = false,
  /** A different profile tapped while one is active; the screen asks before switching. */
  val pendingSwitch: String? = null,
  /** Profile just chosen, shown briefly as success feedback before leaving the screen. */
  val success: String? = null,
)

@AssistedInject
class ProfilePickerViewModel(
  private val directory: ProfileDirectory,
  @ProfileStore
  private val profileStore: DataStore<String?>,
  private val folderSync: FolderSync,
  private val navigator: Navigator,
  @Assisted
  private val sourceId: String,
  @Assisted
  private val origin: Origin,
  dispatcherProvider: DispatcherProvider,
) : RetainedViewModel(MainScope(dispatcherProvider)) {

  private val _state = MutableStateFlow(ProfilePickerViewState())
  val state: StateFlow<ProfilePickerViewState> = _state.asStateFlow()

  init {
    load()
  }

  fun load() {
    scope.launch {
      _state.update { it.copy(loading = true, error = false, current = profileStore.data.first()) }
      try {
        val profiles = directory.list(sourceId)
        _state.update { it.copy(profiles = profiles, loading = false) }
      } catch (e: IOException) {
        Logger.w(e, "Could not load profiles for $sourceId")
        _state.update { it.copy(loading = false, error = true) }
      }
    }
  }

  /** Never switches away from an active profile without asking first. */
  fun requestChoose(name: String) {
    val current = _state.value.current
    if (current != null && current != name) {
      _state.update { it.copy(pendingSwitch = name) }
    } else {
      _state.update { it.copy(pendingSwitch = null) }
      choose(name)
    }
  }

  fun confirmSwitch() {
    val target = _state.value.pendingSwitch ?: return
    _state.update { it.copy(pendingSwitch = null) }
    choose(target)
  }

  fun cancelSwitch() {
    _state.update { it.copy(pendingSwitch = null) }
  }

  fun choose(name: String) {
    scope.launch {
      profileStore.updateData { name }
      folderSync.requestSync()
      showSuccessAndFinish(name)
    }
  }

  fun create(name: String) {
    val trimmed = name.trim()
    if (!ProfileDirectory.isValidName(trimmed)) {
      _state.update { it.copy(invalidName = true) }
      return
    }
    scope.launch {
      try {
        directory.create(sourceId, trimmed)
      } catch (e: IOException) {
        Logger.w(e, "Could not create profile $trimmed for $sourceId")
        _state.update { it.copy(error = true) }
        return@launch
      }
      profileStore.updateData { trimmed }
      folderSync.requestSync()
      showSuccessAndFinish(trimmed)
    }
  }

  private suspend fun showSuccessAndFinish(name: String) {
    _state.update { it.copy(current = name, success = name, pendingSwitch = null) }
    delay(PROFILE_SWITCH_FEEDBACK_MS)
    finish()
  }

  fun back() = navigator.goBack()

  private fun finish() {
    when (origin) {
      Origin.Onboarding -> navigator.goTo(Destination.OnboardingCompletion)
      // back would land on the add-server form again; the library is where the chosen profile shows its effect
      Origin.Default -> navigator.setRoot(Destination.BookOverview)
    }
  }

  @AssistedFactory
  interface Factory {
    fun create(
      sourceId: String,
      origin: Origin,
    ): ProfilePickerViewModel
  }
}

private const val PROFILE_SWITCH_FEEDBACK_MS = 1_200L
