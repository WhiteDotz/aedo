package voice.core.data.store

import dev.zacsweers.metro.Qualifier

@Qualifier
public annotation class OnboardingCompletedStore

@Qualifier
public annotation class CurrentBookStore

@Qualifier
public annotation class AutoRewindAmountStore

@Qualifier
public annotation class SeekTimeStore

@Qualifier
public annotation class SleepTimerPreferenceStore

/** Where the last sleep-timer run stopped counting progress; null when there is nothing to ask. */
@Qualifier
public annotation class SleepStopStore

/** Where the book was when the last sleep timer was armed. */
@Qualifier
public annotation class SleepTimerChainStore

/** The armed sleep timer, persisted so it survives a process death. */
@Qualifier
public annotation class SleepTimerSnapshotStore

@Qualifier
public annotation class GridModeStore

@Qualifier
public annotation class BooksPerRowStore

@Qualifier
public annotation class DarkThemeStore

@Qualifier
public annotation class ThemeModeStore

@Qualifier
public annotation class FadeOutStore

@Qualifier
public annotation class AmountOfBatteryOptimizationRequestedStore

@Qualifier
public annotation class ReviewDialogShownStore

@Qualifier
public annotation class ExcludedBooksStore

@Qualifier
public annotation class NotStartedExpandedStore

@Qualifier
public annotation class FinishedExpandedStore

@Qualifier
public annotation class MediaButtonDoubleClickHandlerStore

@Qualifier
public annotation class MediaButtonTripleClickHandlerStore

@Qualifier
public annotation class LockscreenSliderModeStore

@Qualifier
public annotation class LockscreenSecondaryTextModeStore

@Qualifier
public annotation class ExperimentalPlaybackPersistenceStore

@Qualifier
public annotation class IgnoreFileTagsStore

/** `sourceId.user` / `sourceId.pass` → value; lives in noBackupFilesDir, never in a backup. */
@Qualifier
public annotation class RemoteCredentialStore

/** Download books only on unmetered networks (Wi-Fi). Default true. */
@Qualifier
public annotation class DownloadsOnlyUnmeteredStore

/** The listener's profile name on this phone (the sidecar namespace); null until chosen. Backed up. */
@Qualifier
public annotation class ProfileStore

/** How this device introduces itself in sidecars ("Pixel 7"); device-specific, never backed up. */
@Qualifier
public annotation class DeviceLabelStore

@Qualifier
public annotation class OpenListeningSessionStore

@Qualifier
public annotation class PlaybackToolbarActionsStore

@Qualifier
public annotation class GlobalVolumeGainStore

/** Whether the character list action is shown in the player toolbar/menu. Default false; backed up. */
@Qualifier
public annotation class ShowCharacterListStore
