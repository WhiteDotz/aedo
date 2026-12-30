package voice.features.backup

import android.net.Uri
import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import app.cash.turbine.test
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import voice.core.data.store.snapshot.BackupEntry
import voice.core.data.store.snapshot.BackupExportResult
import voice.core.data.store.snapshot.BackupRepository
import voice.core.data.store.snapshot.BackupStatus
import voice.core.data.store.snapshot.BackupStatusKind
import voice.core.data.store.snapshot.LibrarySnapshotService
import voice.core.data.store.snapshot.RestoreSummary
import voice.core.playback.CurrentBookResolver
import voice.navigation.Navigator
import java.time.Instant

class BackupViewModelTest {

  private val dispatcher = StandardTestDispatcher()
  private val scope = TestScope(dispatcher)
  private val folderFlow = MutableStateFlow<Uri?>(null)
  private val lastBackupFlow = MutableStateFlow<Instant?>(null)
  private val lastRestoreFlow = MutableStateFlow<RestoreSummary?>(null)
  private val statusFlow = MutableStateFlow<BackupStatus?>(null)
  private val busyFlow = MutableStateFlow(false)
  private val repository = mockk<BackupRepository>(relaxUnitFun = true) {
    every { backupFolder } returns folderFlow
    every { lastBackupAt } returns lastBackupFlow
    every { lastRestore } returns lastRestoreFlow
    every { status } returns statusFlow
    every { busy } returns busyFlow
    coEvery { listBackups() } returns emptyList()
    coEvery { exportNow() } returns BackupExportResult.Written
    coEvery { deleteBackup(any()) } returns true
  }
  private val snapshotService = mockk<LibrarySnapshotService>(relaxUnitFun = true) {
    coEvery { flushNow() } just Runs
  }
  private val currentBookResolver = mockk<CurrentBookResolver>(relaxUnitFun = true) {
    coEvery { persistCurrentPosition() } just Runs
  }
  private val navigator = mockk<Navigator>(relaxUnitFun = true)
  private val viewModel by lazy {
    BackupViewModel(
      backupRepository = repository,
      librarySnapshotService = snapshotService,
      currentBookResolver = currentBookResolver,
      navigator = navigator,
    )
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun entry(name: String = "audiolibros-manual-20260101-000000-000-abcd.zip") = BackupEntry(
    uri = mockk(relaxed = true),
    displayName = name,
    savedAt = Instant.parse("2026-01-01T00:00:00Z"),
    manual = true,
    legacy = false,
  )

  @Test
  fun `backupNow flushes position and snapshot before exporting and reloading`() = scope.runTest {
    coEvery { repository.listBackups() } returns listOf(entry())

    viewModel.backupNow()
    advanceUntilIdle()

    coVerifyOrder {
      currentBookResolver.persistCurrentPosition()
      snapshotService.flushNow()
      repository.exportNow()
      repository.listBackups()
    }
  }

  @Test
  fun `restore forwards the chosen save to the repository`() = scope.runTest {
    val selected = entry()

    viewModel.restore(selected)
    advanceUntilIdle()

    coVerify(exactly = 1) { repository.importAndRestore(selected) }
  }

  @Test
  fun `deleteSave deletes the save and refreshes the list`() = scope.runTest {
    val selected = entry()

    viewModel.deleteSave(selected)
    advanceUntilIdle()

    coVerifyOrder {
      repository.deleteBackup(selected)
      repository.listBackups()
    }
  }

  @Test
  fun `onFolderChosen persists the folder and reloads saves`() = scope.runTest {
    val folder = mockk<Uri>(relaxed = true)
    coEvery { repository.listBackups() } returns listOf(entry())

    viewModel.onFolderChosen(folder)
    advanceUntilIdle()

    coVerifyOrder {
      repository.setBackupFolder(folder)
      repository.listBackups()
    }
  }

  @Test
  fun `refreshSaves loads saves into the screen state`() = scope.runTest {
    val saves = listOf(entry())
    coEvery { repository.listBackups() } returns saves

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem().saves shouldBe emptyList()
      viewModel.refreshSaves()
      awaitItem().saves shouldBe saves
    }
  }

  @Test
  fun `clearFolder clears the repository folder and the visible saves`() = scope.runTest {
    coEvery { repository.listBackups() } returns listOf(entry())

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      awaitItem()
      viewModel.refreshSaves()
      var state = awaitItem()
      while (state.saves.isEmpty()) state = awaitItem()

      viewModel.clearFolder()
      while (state.saves.isNotEmpty()) state = awaitItem()

      coVerify(exactly = 1) { repository.clearBackupFolder() }
      state.saves shouldBe emptyList()
    }
  }

  @Test
  fun `refusal and busy states from the repository reach the screen state`() = scope.runTest {
    val folder = mockk<Uri>(relaxed = true)
    folderFlow.value = folder
    lastBackupFlow.value = Instant.parse("2026-01-02T03:04:05Z")
    statusFlow.value = BackupStatus(BackupStatusKind.RefusedNewerBackup)
    lastRestoreFlow.value = RestoreSummary(
      restoredCount = 0,
      unmatched = emptyList(),
      refusedNewerBackup = true,
    )
    busyFlow.value = true

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      var state = awaitItem()
      while (
        state.folder == null ||
        state.lastBackup == null ||
        state.status == null ||
        state.lastRestore == null ||
        !state.busy
      ) {
        state = awaitItem()
      }

      state.folder shouldBe folder
      state.lastBackup shouldBe Instant.parse("2026-01-02T03:04:05Z")
      state.status?.kind shouldBe BackupStatusKind.RefusedNewerBackup
      state.lastRestore?.refusedNewerBackup shouldBe true
      state.busy shouldBe true
      state.saves shouldBe emptyList()
    }
  }

  @Test
  fun `empty folder and no restore yet are exposed as nulls`() = scope.runTest {
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      val state = awaitItem()
      state.folder.shouldBeNull()
      state.lastRestore.shouldBeNull()
      state.status.shouldBeNull()
    }
  }

  @Test
  fun `onClose navigates back`() {
    viewModel.onClose()

    verify(exactly = 1) { navigator.goBack() }
  }
}
