package voice.features.settings

import androidx.datastore.core.DataStore
import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import app.cash.turbine.test
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.common.AppInfoProvider
import voice.core.common.DispatcherProvider
import voice.core.data.GridMode
import voice.core.data.LockscreenSecondaryTextMode
import voice.core.data.LockscreenSliderMode
import voice.core.data.MediaButtonClickAction
import voice.core.data.ThemeMode
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepZoneMode
import voice.core.featureflag.MemoryFeatureFlag
import voice.core.scanner.MediaScanTrigger
import voice.core.sleeptimer.KnockDetector
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin
import java.time.Instant
import java.time.LocalTime
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SettingsViewModelTest {

  private val scope = TestScope()
  private val themeModeStore = MemoryDataStore(ThemeMode.SYSTEM)
  private val autoRewindAmountStore = MemoryDataStore(10)
  private val seekTimeStore = MemoryDataStore(30)
  private val gridModeStore = MemoryDataStore(GridMode.GRID)
  private val booksPerRowStore = MemoryDataStore(2)
  private val sleepTimerPreferenceStore = MemoryDataStore(SleepTimerPreference.Default)
  private val fadeOutStore = MemoryDataStore(10.seconds)
  private val navigator = mockk<Navigator> {
    every { goTo(any()) } just Runs
  }
  private val appInfoProvider = mockk<AppInfoProvider> {
    every { versionName } returns "1.2.3"
  }
  private val folderPickerFeatureFlag = MemoryFeatureFlag(false)
  private val mediaButtonDoubleClickHandlerStore = MemoryDataStore(MediaButtonClickAction.SKIP_FORWARD)
  private val mediaButtonTripleClickHandlerStore = MemoryDataStore(MediaButtonClickAction.SKIP_BACKWARD)
  private val lockscreenSliderModeStore = MemoryDataStore(LockscreenSliderMode.CHAPTER)
  private val lockscreenSecondaryTextModeStore = MemoryDataStore(LockscreenSecondaryTextMode.CHAPTER)
  private val experimentalPlaybackPersistenceStore = MemoryDataStore(false)
  private val ignoreFileTagsStore = MemoryDataStore(false)
  private val showCharacterListStore = MemoryDataStore(false)
  private val mediaScanTrigger = mockk<MediaScanTrigger>(relaxed = true)
  private val knockDetector = mockk<KnockDetector>(relaxed = true)
  private val remoteSources = mockk<RemoteSourceRepo>(relaxed = true)

  private val viewModel = SettingsViewModel(
    themeModeStore = themeModeStore,
    autoRewindAmountStore = autoRewindAmountStore,
    seekTimeStore = seekTimeStore,
    navigator = navigator,
    appInfoProvider = appInfoProvider,
    gridModeStore = gridModeStore,
    booksPerRowStore = booksPerRowStore,
    sleepTimerPreferenceStore = sleepTimerPreferenceStore,
    fadeOutStore = fadeOutStore,
    folderPickerInSettingsFeatureFlag = folderPickerFeatureFlag,
    mediaButtonDoubleClickHandlerStore = mediaButtonDoubleClickHandlerStore,
    mediaButtonTripleClickHandlerStore = mediaButtonTripleClickHandlerStore,
    lockscreenSliderModeStore = lockscreenSliderModeStore,
    lockscreenSecondaryTextModeStore = lockscreenSecondaryTextModeStore,
    experimentalPlaybackPersistenceStore = experimentalPlaybackPersistenceStore,
    ignoreFileTagsStore = ignoreFileTagsStore,
    showCharacterListStore = showCharacterListStore,
    mediaScanTrigger = mediaScanTrigger,
    remoteSources = remoteSources,
    knockDetector = knockDetector,
    dispatcherProvider = DispatcherProvider(scope.coroutineContext, scope.coroutineContext, scope.coroutineContext),
  )

  @Test
  fun `books per row persists independently of library view`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().booksPerRow shouldBe 2
      viewModel.setBooksPerRow(3)
      awaitItem().booksPerRow shouldBe 3
      viewModel.setLibraryView(GridMode.BOOKS)
      awaitItem().booksPerRow shouldBe 3
      viewModel.setBooksPerRow(2)
      awaitItem().booksPerRow shouldBe 2
    }
  }

  @Test
  fun `library view persists books and can return to list and grid`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      awaitItem().gridMode shouldBe GridMode.GRID

      viewModel.setLibraryView(GridMode.BOOKS)
      awaitItem().gridMode shouldBe GridMode.BOOKS
      viewModel.setLibraryView(GridMode.LIST)
      awaitItem().gridMode shouldBe GridMode.LIST
      viewModel.setLibraryView(GridMode.GRID)
      awaitItem().gridMode shouldBe GridMode.GRID
    }
  }

  @Test
  fun `show character list defaults to false and persists changes`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().showCharacterList shouldBe false

      viewModel.setShowCharacterList(true)
      awaitItem().showCharacterList shouldBe true
      showCharacterListStore.data.first() shouldBe true

      viewModel.setShowCharacterList(false)
      awaitItem().showCharacterList shouldBe false
      showCharacterListStore.data.first() shouldBe false
    }
  }

  @Test
  fun `library view changes inline without opening a dialog`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().dialog shouldBe null
      viewModel.setLibraryView(GridMode.BOOKS)
      val changed = awaitItem()
      changed.gridMode shouldBe GridMode.BOOKS
      changed.dialog shouldBe null
    }
  }

  @Test
  fun `theme mode opens its dialog from the row and persists the choice`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().themeMode shouldBe ThemeMode.SYSTEM

      viewModel.onThemeRowClick()
      awaitItem().dialog shouldBe SettingsViewState.Dialog.ThemeMode

      viewModel.setThemeMode(ThemeMode.BLACK)
      awaitItem().themeMode shouldBe ThemeMode.BLACK

      viewModel.dismissDialog()
      awaitItem().dialog shouldBe null
      themeModeStore.data.first() shouldBe ThemeMode.BLACK
    }
  }

  @Test
  fun `lockscreen slider mode is persisted`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      awaitItem().lockscreenSliderMode shouldBe LockscreenSliderMode.CHAPTER

      viewModel.setLockscreenSliderMode(LockscreenSliderMode.AUDIOBOOK)

      awaitItem().lockscreenSliderMode shouldBe LockscreenSliderMode.AUDIOBOOK
    }
  }

  @Test
  fun `lockscreen secondary text mode is persisted`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      awaitItem().lockscreenSecondaryTextMode shouldBe LockscreenSecondaryTextMode.CHAPTER

      viewModel.setLockscreenSecondaryTextMode(LockscreenSecondaryTextMode.AUTHOR)

      awaitItem().lockscreenSecondaryTextMode shouldBe LockscreenSecondaryTextMode.AUTHOR
    }
  }

  @Test
  fun `auto sleep timer settings persist`() = scope.runTest {
    viewModel.setAutoSleepTimer(true)
    viewModel.setAutoSleepTimerStart(LocalTime.of(21, 30))
    viewModel.setAutoSleepTimerEnd(LocalTime.of(5, 45))
    viewModel.setAutoSleepTimerDuration(45)
    advanceUntilIdle()

    sleepTimerPreferenceStore.data.first().let { prefs ->
      prefs.autoSleepTimerEnabled shouldBe true
      prefs.autoSleepStartTime shouldBe LocalTime.of(21, 30)
      prefs.autoSleepEndTime shouldBe LocalTime.of(5, 45)
      prefs.duration shouldBe 45.minutes
    }

    viewModel.setAutoSleepTimer(false)
    advanceUntilIdle()
    sleepTimerPreferenceStore.data.first().autoSleepTimerEnabled shouldBe false
  }

  @Test
  fun `sleep fade out clamps to the supported range and persists`() = scope.runTest {
    viewModel.setSleepFadeOutSeconds(-5)
    advanceUntilIdle()
    fadeOutStore.data.first() shouldBe 0.seconds

    viewModel.setSleepFadeOutSeconds(500)
    advanceUntilIdle()
    fadeOutStore.data.first() shouldBe 120.seconds

    viewModel.setSleepFadeOutSeconds(45)
    advanceUntilIdle()
    fadeOutStore.data.first() shouldBe 45.seconds
  }

  @Test
  fun `sleep tail wake window and extension settings clamp and persist`() = scope.runTest {
    viewModel.setSleepTailMode(SleepZoneMode.TIME)
    viewModel.setSleepTailCountedPercent(-10)
    viewModel.setSleepTailUncountedMinutes(0)
    viewModel.setSleepWakeWindowMinutes(99)
    viewModel.setSleepExtensionMinutes(-4)
    viewModel.setSleepShakeEnabled(false)
    viewModel.setSleepKnockEnabled(true)
    advanceUntilIdle()

    sleepTimerPreferenceStore.data.first().let { prefs ->
      prefs.zoneMode shouldBe SleepZoneMode.TIME
      prefs.zoneCountedPercent shouldBe 0
      prefs.zoneUncountedMinutes shouldBe 1
      prefs.wakeWindowMinutes shouldBe 10
      prefs.extensionMinutes shouldBe 0
      prefs.shakeEnabled shouldBe false
      prefs.knockEnabled shouldBe true
    }

    viewModel.setSleepTailCountedPercent(500)
    viewModel.setSleepTailUncountedMinutes(500)
    viewModel.setSleepWakeWindowMinutes(0)
    viewModel.setSleepExtensionMinutes(500)
    advanceUntilIdle()

    sleepTimerPreferenceStore.data.first().let { prefs ->
      prefs.zoneCountedPercent shouldBe 100
      prefs.zoneUncountedMinutes shouldBe 120
      prefs.wakeWindowMinutes shouldBe 1
      prefs.extensionMinutes shouldBe 60
    }
  }

  @Test
  fun `knock threshold clamps to the shared scale and persists`() = scope.runTest {
    viewModel.setSleepKnockThreshold(0)
    advanceUntilIdle()
    sleepTimerPreferenceStore.data.first().knockThresholdLevel shouldBe 1

    viewModel.setSleepKnockThreshold(99)
    advanceUntilIdle()
    sleepTimerPreferenceStore.data.first().knockThresholdLevel shouldBe 10

    viewModel.setSleepKnockThreshold(7)
    advanceUntilIdle()
    sleepTimerPreferenceStore.data.first().knockThresholdLevel shouldBe 7
  }

  @Test
  fun `knock meter asks the detector again on every read after permission changes`() = scope.runTest {
    val first = flowOf(100.0)
    val granted = flowOf(250.0)
    var current: Flow<Double> = first
    every { knockDetector.meter() } answers { current }

    viewModel.knockMeter().first() shouldBe 100.0
    current = granted
    viewModel.knockMeter().first() shouldBe 250.0

    verify(exactly = 2) { knockDetector.meter().let { } }
  }

  @Test
  fun `ignore tags waits for confirmation before persisting and rescanning`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().ignoreFileTags shouldBe false

      viewModel.setIgnoreFileTags(true)
      val pending = awaitItem()
      pending.dialog shouldBe SettingsViewState.Dialog.IgnoreFileTagsConfirm(true)
      ignoreFileTagsStore.data.first() shouldBe false
      verify(exactly = 0) { mediaScanTrigger.scan(any(), any(), any()) }

      viewModel.confirmIgnoreFileTagsChange()
      var confirmed = awaitItem()
      while (confirmed.dialog != null || !confirmed.ignoreFileTags) confirmed = awaitItem()

      confirmed.dialog shouldBe null
      confirmed.ignoreFileTags shouldBe true
      ignoreFileTagsStore.data.first() shouldBe true
      verify(exactly = 1) {
        mediaScanTrigger.scan(restartIfScanning = true, forceReParse = true, skipIfCompletedWithin = null)
      }
    }
  }

  @Test
  fun `settings navigation opens backup hidden books remote sources and stats`() {
    viewModel.openBackup()
    viewModel.openHiddenBooks()
    viewModel.openRemoteSources()
    viewModel.openListeningStats()

    verify(exactly = 1) { navigator.goTo(Destination.BackupRestore) }
    verify(exactly = 1) { navigator.goTo(Destination.HiddenBooks) }
    verify(exactly = 1) { navigator.goTo(Destination.RemoteSources) }
    verify(exactly = 1) { navigator.goTo(Destination.ListeningStatistics) }
  }

  @Test
  fun `openProfile falls back to remote sources when there is no source`() = scope.runTest {
    coEvery { remoteSources.all() } returns emptyList()

    viewModel.openProfile()
    advanceUntilIdle()

    verify { navigator.goTo(Destination.RemoteSources) }
  }

  @Test
  fun `openProfile opens the first source profile picker`() = scope.runTest {
    val source = RemoteSource(
      id = "src1",
      label = "hp",
      baseUrl = "http://h:5010/",
      username = "casa",
      addedAt = Instant.EPOCH,
    )
    coEvery { remoteSources.all() } returns listOf(source)

    viewModel.openProfile()
    advanceUntilIdle()

    verify { navigator.goTo(Destination.ProfilePicker("src1", Origin.Default)) }
  }

  @Test
  fun `suggest idea opens the ideas discussion form`() {
    viewModel.suggestIdea()

    verify {
      navigator.goTo(
        Destination.Website(
          "https://github.com/whitedotx/audiolibros/discussions/categories/ideas",
        ),
      )
    }
  }

  @Test
  fun `report problem opens the bug form with app version`() {
    viewModel.reportProblem()

    verify {
      navigator.goTo(
        match<Destination.Website> {
          it.url.startsWith("https://github.com/whitedotx/audiolibros/issues/new?") &&
            it.url.contains("template=bug.yml") &&
            it.url.contains("version=1.2.3") &&
            it.url.contains("androidversion=") &&
            it.url.contains("device=")
        },
      )
    }
  }
}

private class MemoryDataStore<T>(initial: T) : DataStore<T> {

  private val value = MutableStateFlow(initial)

  override val data: Flow<T> get() = value

  override suspend fun updateData(transform: suspend (t: T) -> T): T {
    return value.updateAndGet { transform(it) }
  }
}
