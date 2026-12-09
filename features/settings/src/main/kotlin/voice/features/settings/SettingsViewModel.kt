package voice.features.settings

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import voice.core.common.AppInfoProvider
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.common.RetainedViewModel
import voice.core.data.GridMode
import voice.core.data.LockscreenSecondaryTextMode
import voice.core.data.LockscreenSliderMode
import voice.core.data.MediaButtonClickAction
import voice.core.data.ThemeMode
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepZoneMode
import voice.core.data.store.AutoRewindAmountStore
import voice.core.data.store.BooksPerRowStore
import voice.core.data.store.ExperimentalPlaybackPersistenceStore
import voice.core.data.store.FadeOutStore
import voice.core.data.store.GridModeStore
import voice.core.data.store.IgnoreFileTagsStore
import voice.core.data.store.LockscreenSecondaryTextModeStore
import voice.core.data.store.LockscreenSliderModeStore
import voice.core.data.store.MediaButtonDoubleClickHandlerStore
import voice.core.data.store.MediaButtonTripleClickHandlerStore
import voice.core.data.store.SeekTimeStore
import voice.core.data.store.ShowCharacterListStore
import voice.core.data.store.SleepTimerPreferenceStore
import voice.core.data.store.ThemeModeStore
import voice.core.featureflag.FeatureFlag
import voice.core.featureflag.FolderPickerInSettingsFeatureFlagQualifier
import voice.core.scanner.MediaScanTrigger
import voice.core.sleeptimer.KnockDetector
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Inject
class SettingsViewModel(
  @ThemeModeStore
  private val themeModeStore: DataStore<ThemeMode>,
  @AutoRewindAmountStore
  private val autoRewindAmountStore: DataStore<Int>,
  @SeekTimeStore
  private val seekTimeStore: DataStore<Int>,
  private val navigator: Navigator,
  private val appInfoProvider: AppInfoProvider,
  @GridModeStore
  private val gridModeStore: DataStore<GridMode>,
  @BooksPerRowStore
  private val booksPerRowStore: DataStore<Int>,
  @SleepTimerPreferenceStore
  private val sleepTimerPreferenceStore: DataStore<SleepTimerPreference>,
  @FadeOutStore
  private val fadeOutStore: DataStore<Duration>,
  @FolderPickerInSettingsFeatureFlagQualifier
  private val folderPickerInSettingsFeatureFlag: FeatureFlag<Boolean>,
  @MediaButtonDoubleClickHandlerStore
  private val mediaButtonDoubleClickHandlerStore: DataStore<MediaButtonClickAction>,
  @MediaButtonTripleClickHandlerStore
  private val mediaButtonTripleClickHandlerStore: DataStore<MediaButtonClickAction>,
  @LockscreenSliderModeStore
  private val lockscreenSliderModeStore: DataStore<LockscreenSliderMode>,
  @LockscreenSecondaryTextModeStore
  private val lockscreenSecondaryTextModeStore: DataStore<LockscreenSecondaryTextMode>,
  @ExperimentalPlaybackPersistenceStore
  private val experimentalPlaybackPersistenceStore: DataStore<Boolean>,
  @IgnoreFileTagsStore
  private val ignoreFileTagsStore: DataStore<Boolean>,
  @ShowCharacterListStore
  private val showCharacterListStore: DataStore<Boolean>,
  private val mediaScanTrigger: MediaScanTrigger,
  private val remoteSources: RemoteSourceRepo,
  private val knockDetector: KnockDetector,
  dispatcherProvider: DispatcherProvider,
) : RetainedViewModel(MainScope(dispatcherProvider)),
  SettingsListener {
  private val _viewEffects = MutableSharedFlow<SettingsViewEffect>(extraBufferCapacity = 1)
  internal val viewEffects: SharedFlow<SettingsViewEffect> = _viewEffects.asSharedFlow()
  private val dialog = mutableStateOf<SettingsViewState.Dialog?>(null)

  /**
   * Cold: the microphone opens only while the calibrator in settings collects it. A function, not a
   * captured value, because the detector answers `emptyFlow()` when RECORD_AUDIO is still missing —
   * and the calibrator asks for the permission itself, so the answer has to be re-asked after the grant.
   */
  internal fun knockMeter(): Flow<Double> = knockDetector.meter()

  @Composable
  fun viewState(): SettingsViewState {
    val themeMode by remember { themeModeStore.data }.collectAsState(initial = ThemeMode.SYSTEM)
    val autoRewindAmount by remember { autoRewindAmountStore.data }.collectAsState(initial = 0)
    val seekTime by remember { seekTimeStore.data }.collectAsState(initial = 0)
    val gridMode by remember { gridModeStore.data }.collectAsState(initial = GridMode.GRID)
    val booksPerRow by remember { booksPerRowStore.data }.collectAsState(initial = 2)
    val autoSleepTimer by remember { sleepTimerPreferenceStore.data }.collectAsState(
      initial = SleepTimerPreference.Default,
    )
    val showFolderPickerEntry = remember {
      folderPickerInSettingsFeatureFlag.get()
    }
    val mediaButtonDoubleClickAction by remember { mediaButtonDoubleClickHandlerStore.data }.collectAsState(
      initial = MediaButtonClickAction.SKIP_FORWARD,
    )
    val mediaButtonTripleClickAction by remember { mediaButtonTripleClickHandlerStore.data }.collectAsState(
      initial = MediaButtonClickAction.SKIP_BACKWARD,
    )
    val lockscreenSliderMode by remember { lockscreenSliderModeStore.data }.collectAsState(
      initial = LockscreenSliderMode.CHAPTER,
    )
    val lockscreenSecondaryTextMode by remember { lockscreenSecondaryTextModeStore.data }.collectAsState(
      initial = LockscreenSecondaryTextMode.CHAPTER,
    )
    val experimentalPlaybackPersistenceEnabled by remember { experimentalPlaybackPersistenceStore.data }.collectAsState(
      initial = false,
    )
    val ignoreFileTags by remember { ignoreFileTagsStore.data }.collectAsState(initial = false)
    val showCharacterList by remember { showCharacterListStore.data }.collectAsState(initial = false)
    val fadeOut by remember { fadeOutStore.data }.collectAsState(initial = 10.seconds)
    return SettingsViewState(
      themeMode = themeMode,
      seekTimeInSeconds = seekTime,
      autoRewindInSeconds = autoRewindAmount,
      dialog = dialog.value,
      appVersion = appInfoProvider.versionName,
      booksPerRow = booksPerRow.coerceIn(2, 3),
      gridMode = when (gridMode) {
        GridMode.FOLLOW_DEVICE -> GridMode.BOOKS
        else -> gridMode
      },
      autoSleepTimer = SettingsViewState.AutoSleepTimerViewState(
        enabled = autoSleepTimer.autoSleepTimerEnabled,
        startTime = autoSleepTimer.autoSleepStartTime,
        endTime = autoSleepTimer.autoSleepEndTime,
        duration = autoSleepTimer.duration,
      ),
      showFolderPickerEntry = showFolderPickerEntry,
      mediaButtonDoubleClickAction = mediaButtonDoubleClickAction,
      mediaButtonTripleClickAction = mediaButtonTripleClickAction,
      lockscreenSliderMode = lockscreenSliderMode,
      lockscreenSecondaryTextMode = lockscreenSecondaryTextMode,
      experimentalPlaybackPersistenceEnabled = experimentalPlaybackPersistenceEnabled,
      sleepTimerAutoResetEnabled = autoSleepTimer.autoResetEnabled,
      sleep = SettingsViewState.SleepSettingsViewState(
        fadeOutSeconds = fadeOut.inWholeSeconds.toInt(),
        tailMode = autoSleepTimer.zoneMode,
        countedPercent = autoSleepTimer.zoneCountedPercent,
        uncountedMinutes = autoSleepTimer.zoneUncountedMinutes,
        wakeWindowMinutes = autoSleepTimer.wakeWindowMinutes,
        extensionMinutes = autoSleepTimer.extensionMinutes,
        shakeEnabled = autoSleepTimer.shakeEnabled,
        knockEnabled = autoSleepTimer.knockEnabled,
        knockThresholdLevel = autoSleepTimer.knockThresholdLevel,
      ),
      ignoreFileTags = ignoreFileTags,
      showCharacterList = showCharacterList,
    )
  }

  override fun close() {
    navigator.goBack()
  }

  override fun onThemeRowClick() {
    dialog.value = SettingsViewState.Dialog.ThemeMode
  }

  override fun setThemeMode(mode: ThemeMode) {
    scope.launch {
      themeModeStore.updateData { mode }
    }
  }

  override fun setLibraryView(mode: GridMode) {
    scope.launch {
      gridModeStore.updateData { mode }
    }
  }

  override fun setBooksPerRow(count: Int) {
    require(count in 2..3)
    scope.launch { booksPerRowStore.updateData { count } }
  }

  override fun seekAmountChanged(seconds: Int) {
    scope.launch {
      seekTimeStore.updateData { seconds }
    }
  }

  override fun onSeekAmountRowClick() {
    dialog.value = SettingsViewState.Dialog.SeekTime
  }

  override fun autoRewindAmountChang(seconds: Int) {
    scope.launch {
      autoRewindAmountStore.updateData { seconds }
    }
  }

  override fun onAutoRewindRowClick() {
    dialog.value = SettingsViewState.Dialog.AutoRewindAmount
  }

  override fun onAutoSleepTimerDurationClick() {
    dialog.value = SettingsViewState.Dialog.AutoSleepTimerDuration
  }

  override fun dismissDialog() {
    dialog.value = null
  }

  override fun openFolderPicker() {
    navigator.goTo(Destination.FolderPicker)
  }

  override fun setAutoSleepTimer(checked: Boolean) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { currentPrefs ->
        currentPrefs.copy(autoSleepTimerEnabled = checked)
      }
    }
  }

  override fun setAutoSleepTimerStart(time: LocalTime) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { currentPrefs ->
        currentPrefs.copy(autoSleepStartTime = time)
      }
    }
  }

  override fun setAutoSleepTimerEnd(time: LocalTime) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { currentPrefs ->
        currentPrefs.copy(autoSleepEndTime = time)
      }
    }
  }

  override fun setAutoSleepTimerDuration(minutes: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { currentPrefs ->
        currentPrefs.copy(duration = minutes.minutes)
      }
    }
  }

  override fun onAppVersionClick() {}

  override fun openListeningStats() {
    navigator.goTo(Destination.ListeningStatistics)
  }

  override fun openHiddenBooks() {
    navigator.goTo(Destination.HiddenBooks)
  }

  override fun openRemoteSources() {
    navigator.goTo(Destination.RemoteSources)
  }

  override fun openProfile() {
    scope.launch {
      val source = remoteSources.all().firstOrNull()
      navigator.goTo(if (source == null) Destination.RemoteSources else Destination.ProfilePicker(source.id, Origin.Default))
    }
  }

  override fun openBackup() {
    navigator.goTo(Destination.BackupRestore)
  }

  override fun openLicenses() {
    navigator.goTo(Destination.OpenSourceLicenses)
  }

  override fun openPrivacyPolicy() {
    navigator.goTo(Destination.Website(PRIVACY_POLICY_URL))
  }

  override fun suggestIdea() {
    navigator.goTo(Destination.Website(IDEAS_URL))
  }

  override fun reportProblem() {
    val query = listOf(
      "template" to "bug.yml",
      "version" to appInfoProvider.versionName,
      "androidversion" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
      "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
    ).joinToString("&") { (name, value) ->
      "${name.urlEncoded()}=${value.urlEncoded()}"
    }
    val url = "$BUG_REPORT_URL?$query"
    navigator.goTo(Destination.Website(url))
  }

  override fun openDiagnosticsLog() {
    navigator.goTo(Destination.DiagnosticsLog)
  }

  override fun onMediaButtonDoubleClickRowClick() {
    dialog.value = SettingsViewState.Dialog.MediaButtonDoubleClickAction
  }

  override fun onMediaButtonTripleClickRowClick() {
    dialog.value = SettingsViewState.Dialog.MediaButtonTripleAction
  }

  override fun setMediaButtonDoubleClickAction(action: MediaButtonClickAction) {
    scope.launch {
      mediaButtonDoubleClickHandlerStore.updateData { action }
    }
  }

  override fun setMediaButtonTripleClickAction(action: MediaButtonClickAction) {
    scope.launch {
      mediaButtonTripleClickHandlerStore.updateData { action }
    }
  }

  override fun onLockscreenSliderRowClick() {
    dialog.value = SettingsViewState.Dialog.LockscreenSliderMode
  }

  override fun setLockscreenSliderMode(mode: LockscreenSliderMode) {
    scope.launch {
      lockscreenSliderModeStore.updateData { mode }
    }
  }

  override fun onLockscreenSecondaryTextRowClick() {
    dialog.value = SettingsViewState.Dialog.LockscreenSecondaryTextMode
  }

  override fun setLockscreenSecondaryTextMode(mode: LockscreenSecondaryTextMode) {
    scope.launch {
      lockscreenSecondaryTextModeStore.updateData { mode }
    }
  }

  override fun setExperimentalPlaybackPersistence(enabled: Boolean) {
    scope.launch {
      experimentalPlaybackPersistenceStore.updateData { enabled }
    }
  }

  override fun onExperimentalPlaybackPersistenceInfoClick() {
    dialog.value = SettingsViewState.Dialog.ExperimentalPlaybackPersistenceInfo
  }

  override fun setSleepTimerAutoReset(enabled: Boolean) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = enabled) }
    }
  }

  override fun onSleepTimerAutoResetInfoClick() {
    dialog.value = SettingsViewState.Dialog.SleepTimerAutoResetInfo
  }

  override fun onSleepFadeOutClick() {
    dialog.value = SettingsViewState.Dialog.SleepFadeOut
  }

  override fun setSleepFadeOutSeconds(seconds: Int) {
    scope.launch {
      fadeOutStore.updateData { seconds.coerceIn(0, MAX_FADE_OUT_SECONDS).seconds }
    }
  }

  override fun onSleepTailClick() {
    scope.launch {
      val mode = sleepTimerPreferenceStore.data.first().zoneMode
      dialog.value = SettingsViewState.Dialog.SleepTail(mode)
    }
  }

  override fun setSleepTailMode(mode: SleepZoneMode) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { it.copy(zoneMode = mode) }
    }
  }

  override fun setSleepTailCountedPercent(percent: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData {
        it.copy(
          zoneCountedPercent = percent.coerceIn(
            SleepTimerPreference.MIN_COUNTED_PERCENT,
            SleepTimerPreference.MAX_COUNTED_PERCENT,
          ),
        )
      }
    }
  }

  override fun setSleepTailUncountedMinutes(minutes: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData {
        it.copy(
          zoneUncountedMinutes = minutes.coerceIn(
            SleepTimerPreference.MIN_UNCOUNTED_MINUTES,
            SleepTimerPreference.MAX_UNCOUNTED_MINUTES,
          ),
        )
      }
    }
  }

  override fun onSleepWakeWindowClick() {
    dialog.value = SettingsViewState.Dialog.SleepWakeWindow
  }

  override fun setSleepWakeWindowMinutes(minutes: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData {
        it.copy(
          wakeWindowMinutes = minutes.coerceIn(
            SleepTimerPreference.MIN_WAKE_WINDOW_MINUTES,
            SleepTimerPreference.MAX_WAKE_WINDOW_MINUTES,
          ),
        )
      }
    }
  }

  override fun onSleepExtensionClick() {
    dialog.value = SettingsViewState.Dialog.SleepExtension
  }

  override fun setSleepExtensionMinutes(minutes: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData {
        it.copy(
          extensionMinutes = minutes.coerceIn(
            SleepTimerPreference.MIN_EXTENSION_MINUTES,
            SleepTimerPreference.MAX_EXTENSION_MINUTES,
          ),
        )
      }
    }
  }

  override fun setSleepShakeEnabled(enabled: Boolean) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { it.copy(shakeEnabled = enabled) }
    }
  }

  override fun setSleepKnockEnabled(enabled: Boolean) {
    scope.launch {
      sleepTimerPreferenceStore.updateData { it.copy(knockEnabled = enabled) }
    }
  }

  override fun setSleepKnockThreshold(level: Int) {
    scope.launch {
      sleepTimerPreferenceStore.updateData {
        it.copy(
          knockThresholdLevel = level.coerceIn(
            SleepTimerPreference.MIN_KNOCK_THRESHOLD_LEVEL,
            SleepTimerPreference.MAX_KNOCK_THRESHOLD_LEVEL,
          ),
        )
      }
    }
  }

  override fun setIgnoreFileTags(enabled: Boolean) {
    dialog.value = SettingsViewState.Dialog.IgnoreFileTagsConfirm(enabled)
  }

  override fun onIgnoreFileTagsInfoClick() {
    dialog.value = SettingsViewState.Dialog.IgnoreFileTagsInfo
  }

  override fun confirmIgnoreFileTagsChange() {
    val newValue = (dialog.value as? SettingsViewState.Dialog.IgnoreFileTagsConfirm)?.newValue ?: return
    dismissDialog()
    scope.launch {
      ignoreFileTagsStore.updateData { newValue }
      // forceReParse re-derives chapter names per book during the scan; no global chapter wipe,
      // so a scan that can't read files (e.g. a dropped permission) won't blank the library.
      mediaScanTrigger.scan(restartIfScanning = true, forceReParse = true)
    }
  }

  override fun setShowCharacterList(enabled: Boolean) {
    scope.launch {
      showCharacterListStore.updateData { enabled }
    }
  }
}

private fun String.urlEncoded(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.name())

private const val MAX_FADE_OUT_SECONDS = 120

private const val IDEAS_URL = "https://github.com/whitedotx/audiolibros/discussions/categories/ideas"
private const val BUG_REPORT_URL = "https://github.com/whitedotx/audiolibros/issues/new"
private const val PRIVACY_POLICY_URL = "https://github.com/whitedotx/audiolibros/blob/main/PRIVACY.md"
