package voice.features.settings

import voice.core.data.GridMode
import voice.core.data.LockscreenSecondaryTextMode
import voice.core.data.LockscreenSliderMode
import voice.core.data.MediaButtonClickAction
import voice.core.data.ThemeMode
import voice.core.data.sleeptimer.SleepZoneMode
import java.time.LocalTime

interface SettingsListener {
  fun close()
  fun onThemeRowClick()
  fun setThemeMode(mode: ThemeMode)
  fun setLibraryView(mode: GridMode)
  fun setBooksPerRow(count: Int)
  fun seekAmountChanged(seconds: Int)
  fun onSeekAmountRowClick()
  fun autoRewindAmountChang(seconds: Int)
  fun onAutoRewindRowClick()
  fun onAutoSleepTimerDurationClick()
  fun dismissDialog()
  fun setAutoSleepTimer(checked: Boolean)
  fun setAutoSleepTimerStart(time: LocalTime)
  fun setAutoSleepTimerEnd(time: LocalTime)
  fun setAutoSleepTimerDuration(minutes: Int)
  fun openFolderPicker()
  fun onAppVersionClick()

  fun openListeningStats()
  fun openHiddenBooks()
  fun openRemoteSources()
  fun openProfile()
  fun openBackup()
  fun openLicenses()
  fun openPrivacyPolicy()
  fun suggestIdea()
  fun reportProblem()
  fun openDiagnosticsLog()

  fun onMediaButtonDoubleClickRowClick()
  fun onMediaButtonTripleClickRowClick()
  fun setMediaButtonDoubleClickAction(action: MediaButtonClickAction)
  fun setMediaButtonTripleClickAction(action: MediaButtonClickAction)

  fun onLockscreenSliderRowClick()
  fun setLockscreenSliderMode(mode: LockscreenSliderMode)
  fun onLockscreenSecondaryTextRowClick()
  fun setLockscreenSecondaryTextMode(mode: LockscreenSecondaryTextMode)

  fun setExperimentalPlaybackPersistence(enabled: Boolean)
  fun onExperimentalPlaybackPersistenceInfoClick()

  fun setSleepTimerAutoReset(enabled: Boolean)
  fun onSleepTimerAutoResetInfoClick()

  fun onSleepFadeOutClick()
  fun setSleepFadeOutSeconds(seconds: Int)
  fun onSleepTailClick()
  fun setSleepTailMode(mode: SleepZoneMode)
  fun setSleepTailCountedPercent(percent: Int)
  fun setSleepTailUncountedMinutes(minutes: Int)
  fun onSleepWakeWindowClick()
  fun setSleepWakeWindowMinutes(minutes: Int)
  fun onSleepExtensionClick()
  fun setSleepExtensionMinutes(minutes: Int)
  fun setSleepShakeEnabled(enabled: Boolean)
  fun setSleepKnockEnabled(enabled: Boolean)
  fun setSleepKnockThreshold(level: Int)

  fun setIgnoreFileTags(enabled: Boolean)
  fun onIgnoreFileTagsInfoClick()
  fun confirmIgnoreFileTagsChange()
  fun setShowCharacterList(enabled: Boolean)

  companion object {
    fun noop() = object : SettingsListener {
      override fun close() {}
      override fun onThemeRowClick() {}
      override fun setThemeMode(mode: ThemeMode) {}
      override fun setLibraryView(mode: GridMode) {}
      override fun setBooksPerRow(count: Int) {}
      override fun seekAmountChanged(seconds: Int) {}
      override fun onSeekAmountRowClick() {}
      override fun autoRewindAmountChang(seconds: Int) {}
      override fun onAutoRewindRowClick() {}
      override fun onAutoSleepTimerDurationClick() {}
      override fun dismissDialog() {}
      override fun setAutoSleepTimer(checked: Boolean) {}
      override fun setAutoSleepTimerStart(time: LocalTime) {}
      override fun setAutoSleepTimerEnd(time: LocalTime) {}
      override fun setAutoSleepTimerDuration(minutes: Int) {}
      override fun openFolderPicker() {}
      override fun onAppVersionClick() {}
      override fun openListeningStats() {}
      override fun openHiddenBooks() {}
      override fun openRemoteSources() {}
      override fun openProfile() {}
      override fun openBackup() {}
      override fun openLicenses() {}
      override fun openPrivacyPolicy() {}
      override fun suggestIdea() {}
      override fun reportProblem() {}
      override fun openDiagnosticsLog() {}

      override fun onMediaButtonDoubleClickRowClick() {}
      override fun onMediaButtonTripleClickRowClick() {}
      override fun setMediaButtonDoubleClickAction(action: MediaButtonClickAction) {}
      override fun setMediaButtonTripleClickAction(action: MediaButtonClickAction) {}

      override fun onLockscreenSliderRowClick() {}
      override fun setLockscreenSliderMode(mode: LockscreenSliderMode) {}
      override fun onLockscreenSecondaryTextRowClick() {}
      override fun setLockscreenSecondaryTextMode(mode: LockscreenSecondaryTextMode) {}

      override fun setExperimentalPlaybackPersistence(enabled: Boolean) {}
      override fun onExperimentalPlaybackPersistenceInfoClick() {}

      override fun setSleepTimerAutoReset(enabled: Boolean) {}
      override fun onSleepTimerAutoResetInfoClick() {}

      override fun onSleepFadeOutClick() {}
      override fun setSleepFadeOutSeconds(seconds: Int) {}
      override fun onSleepTailClick() {}
      override fun setSleepTailMode(mode: SleepZoneMode) {}
      override fun setSleepTailCountedPercent(percent: Int) {}
      override fun setSleepTailUncountedMinutes(minutes: Int) {}
      override fun onSleepWakeWindowClick() {}
      override fun setSleepWakeWindowMinutes(minutes: Int) {}
      override fun onSleepExtensionClick() {}
      override fun setSleepExtensionMinutes(minutes: Int) {}
      override fun setSleepShakeEnabled(enabled: Boolean) {}
      override fun setSleepKnockEnabled(enabled: Boolean) {}
      override fun setSleepKnockThreshold(level: Int) {}

      override fun setIgnoreFileTags(enabled: Boolean) {}
      override fun onIgnoreFileTagsInfoClick() {}
      override fun confirmIgnoreFileTagsChange() {}
      override fun setShowCharacterList(enabled: Boolean) {}
    }
  }
}
