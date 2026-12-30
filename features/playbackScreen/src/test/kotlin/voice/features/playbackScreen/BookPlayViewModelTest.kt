package voice.features.playbackScreen

import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import app.cash.turbine.test
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.data.Book
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.ListeningEventType
import voice.core.data.MarkData
import voice.core.data.PlaybackToolbarAction
import voice.core.data.repo.BookCharacterRepo
import voice.core.data.repo.BookmarkRepo
import voice.core.data.sleeptimer.SleepStop
import voice.core.data.sleeptimer.SleepTimerChain
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepTimerStart
import voice.core.foldersync.FolderSync
import voice.core.foldersync.PendingTakeOver
import voice.core.foldersync.TakenOverPosition
import voice.core.playback.CurrentBookResolver
import voice.core.playback.LivePlaybackState
import voice.core.playback.PlayerController
import voice.core.playback.misc.Decibel
import voice.core.playback.overlay
import voice.core.playback.playstate.PlayStateManager
import voice.core.sleeptimer.SleepTimer
import voice.core.sleeptimer.SleepTimerMode
import voice.core.sleeptimer.SleepTimerMode.TimedWithDuration
import voice.core.sleeptimer.SleepTimerState
import voice.features.sleepTimer.SleepTimerViewState
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

class BookPlayViewModelTest {

  private val scope = TestScope()
  private val sleepTimerDataStore = MemoryDataStore(SleepTimerPreference.Default.copy(duration = 5.minutes))
  private val book = book()
  private val currentBookStoreId = MemoryDataStore<BookId?>(book.id)
  private val globalVolumeGainStore = MemoryDataStore<Float?>(null)
  private val folderSync = mockk<FolderSync>(relaxUnitFun = true) { coEvery { applyPending(any()) } returns null }
  private val sleepTimer = mockk<SleepTimer> {
    val stateFlow = MutableStateFlow<SleepTimerState>(SleepTimerState.Disabled)
    every {
      state
    } returns stateFlow
    every {
      enable(any())
    } answers {
      stateFlow.value = when (val mode = firstArg<SleepTimerMode>()) {
        is TimedWithDuration -> SleepTimerState.Enabled.WithDuration(mode.duration)
        SleepTimerMode.TimedWithDefault -> SleepTimerState.Enabled.WithDuration(runBlocking { sleepTimerDataStore.data.first() }.duration)
        is SleepTimerMode.EndOfChapter -> SleepTimerState.Enabled.WithEndOfChapter(mode.chapters)
      }
    }
    every {
      disable()
    } answers {
      stateFlow.value = SleepTimerState.Disabled
    }
    every {
      extend(any())
    } answers {
      val current = stateFlow.value
      if (current is SleepTimerState.Enabled.WithDuration) {
        val extraNanos = firstArg<Long>()
        stateFlow.value = SleepTimerState.Enabled.WithDuration(current.leftDuration + extraNanos.nanoseconds)
      }
    }
  }

  private val player = mockk<PlayerController> {
    every { pauseIfCurrentBookDifferentFrom(any()) } just Runs
    every { setGain(any(), any()) } returns Job().apply { complete() }
    every { setPosition(any(), any(), any()) } just Runs
    coEvery { awaitGainChanges() } just Runs
  }
  private val playStateManager = mockk<PlayStateManager> {
    every { flow } returns MutableStateFlow(PlayStateManager.PlayState.Paused)
  }
  private val currentBookResolver = mockk<CurrentBookResolver> {
    coEvery { book(book.id) } returns book
  }
  private val bookmarkRepository = mockk<BookmarkRepo>(relaxed = true)
  private val viewModel = BookPlayViewModel(
    bookRepository = mockk {
      coEvery { get(book.id) } returns book
      every { flow(book.id) } returns MutableStateFlow(book)
    },
    currentBookResolver = currentBookResolver,
    player = player,
    sleepTimer = sleepTimer,
    playStateManager = playStateManager,
    currentBookStoreId = currentBookStoreId,
    navigator = mockk(),
    bookmarkRepository = bookmarkRepository,
    characterRepo = mockk<BookCharacterRepo> {
      every { characterCount(any()) } returns flowOf(0)
    },
    chapterNameOverrideRepo = mockk {
      every { overridesForBook(any()) } returns flowOf(emptyList())
    },
    volumeGainFormatter = VolumeGainFormatter(),
    batteryOptimization = mockk(),
    sleepTimerPreferenceStore = sleepTimerDataStore,
    sleepStopStore = MemoryDataStore<SleepStop?>(null),
    sleepTimerChainStore = MemoryDataStore(SleepTimerChain.EMPTY),
    seekTimeStore = MemoryDataStore(20),
    toolbarActionsStore = MemoryDataStore(PlaybackToolbarAction.DEFAULT),
    showCharacterListStore = MemoryDataStore(false),
    globalVolumeGainStore = globalVolumeGainStore,
    folderSync = folderSync,
    clock = Clock.fixed(Instant.parse("2026-12-07T23:00:00Z"), ZoneOffset.UTC),
    bookId = book.id,
    dispatcherProvider = DispatcherProvider(scope.coroutineContext, scope.coroutineContext, scope.coroutineContext),
  )

  @Test
  fun `opening the player applies a pending take over and emits the snackbar effect`() = scope.runTest {
    val taken = PendingTakeOver(
      bookId = book.id,
      from = TakenOverPosition(book.chapters[0].id, 0, Instant.EPOCH),
      fromSpeed = 1F,
      to = TakenOverPosition(book.chapters[1].id, 3000, Instant.ofEpochMilli(2000)),
      speed = 1F,
      deviceLabel = "ana · Pixel",
    )
    coEvery { folderSync.applyPending(book.id) } returns taken
    // a fresh model: the init block of the shared one already ran before this stub existed
    val viewModel = viewModel()

    advanceUntilIdle()

    // the second file starts after the three marks of the first one; 3 s into its first mark
    viewModel.takeOverNotice.value shouldBe TakeOverNotice(taken, chapterNumber = 4, position = 3000)
    viewModel.takeOverNoticeShown()
    viewModel.takeOverNotice.value shouldBe null
  }

  @Test
  fun `the take over notice counts chapter marks and positions inside the mark, like the player`() = scope.runTest {
    val taken = PendingTakeOver(
      bookId = book.id,
      from = TakenOverPosition(book.chapters[0].id, 0, Instant.EPOCH),
      fromSpeed = 1F,
      to = TakenOverPosition(book.chapters[0].id, 2.minutes.inWholeMilliseconds + 57_000, Instant.ofEpochMilli(2000)),
      speed = 1F,
      deviceLabel = "ana · Pixel",
    )
    coEvery { folderSync.applyPending(book.id) } returns taken
    val viewModel = viewModel()

    advanceUntilIdle()

    // "Middle Section" is the second mark of the first file and starts at 2:00
    viewModel.takeOverNotice.value shouldBe TakeOverNotice(taken, chapterNumber = 2, position = 57_000)
  }

  @Test
  fun `undo from the snackbar calls folderSync undo`() = scope.runTest {
    val taken = PendingTakeOver(
      bookId = book.id,
      from = TakenOverPosition(book.chapters[0].id, 0, Instant.EPOCH),
      fromSpeed = 1F,
      to = TakenOverPosition(book.chapters[1].id, 3000, Instant.ofEpochMilli(2000)),
      speed = 1F,
      deviceLabel = null,
    )

    viewModel.undoTakeOver(taken)
    advanceUntilIdle()

    coVerify { folderSync.undo(taken) }
  }

  @Test
  fun `volume boost sends global mode and restores saved values across books`() = scope.runTest {
    viewModel.onVolumeGainIconClick()
    advanceUntilIdle()
    viewModel.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.VolumeGainDialog>().remember shouldBe false
    val otherBook = book().let { it.copy(content = it.content.copy(gain = 2F)) }
    coEvery { currentBookResolver.book(otherBook.id) } returns otherBook
    for ((gain, remember) in listOf(3F to false, 3F to true, 6F to true, 0F to true, 0F to false)) {
      viewModel.onVolumeGainChanged(Decibel(gain), remember)
      viewModel.onVolumeGainChanged(Decibel(gain)) // Slider changes must keep the checkbox state.
      advanceUntilIdle()
      val dialog = viewModel.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.VolumeGainDialog>()
      dialog.gain shouldBe Decibel(gain)
      dialog.remember shouldBe remember
      verify(exactly = 2) { player.setGain(Decibel(gain), remember) }

      globalVolumeGainStore.updateData { if (remember) gain else null } // Saving is owned by the real player.
      val reopened = viewModel(book = otherBook)
      reopened.onVolumeGainIconClick()
      advanceUntilIdle()
      val restored = reopened.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.VolumeGainDialog>()
      restored.gain shouldBe Decibel(if (remember) gain else 2F)
      restored.remember shouldBe remember
    }
  }

  @Test
  fun `same and new playback screens wait for saves still in controller transport`() = scope.runTest {
    val save = Job()
    every { player.setGain(Decibel(6F), true) } returns save
    coEvery { player.awaitGainChanges() } coAnswers { save.join() }
    viewModel.onVolumeGainIconClick()
    advanceUntilIdle()
    viewModel.onVolumeGainChanged(Decibel(6F), remember = true)
    viewModel.dismissDialog()
    val screens = listOf(viewModel, viewModel())
    screens.forEach { it.onVolumeGainIconClick() }
    runCurrent()
    screens.forEach { it.dialogState.value shouldBe null }

    globalVolumeGainStore.updateData { 6F }
    save.complete()
    advanceUntilIdle()
    screens.forEach {
      val dialog = it.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.VolumeGainDialog>()
      dialog.gain shouldBe Decibel(6F)
      dialog.remember shouldBe true
    }
  }

  @Test
  fun `a new playback screen waits for already queued global saves`() = scope.runTest {
    val releaseSave = CompletableDeferred<Unit>()
    val save = backgroundScope.launch {
      globalVolumeGainStore.updateData {
        releaseSave.await()
        6F
      }
    }
    runCurrent()
    val reopened = viewModel()
    reopened.onVolumeGainIconClick()
    runCurrent()
    reopened.dialogState.value shouldBe null

    releaseSave.complete(Unit)
    save.join()
    advanceUntilIdle()
    val dialog = reopened.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.VolumeGainDialog>()
    dialog.gain shouldBe Decibel(6F)
    dialog.remember shouldBe true
  }

  @Test
  fun sleepTimerValueChanging() = scope.runTest {
    fun assertDialogSleepTime(expected: Int) {
      viewModel.dialogState.value shouldBe BookPlayDialogViewState.SleepTimer(SleepTimerViewState.Off(expected))
    }

    viewModel.toggleSleepTimer()
    yield()
    assertDialogSleepTime(5)

    suspend fun incrementAndAssert(time: Int) {
      viewModel.incrementSleepTime()
      yield()
      assertDialogSleepTime(time)
    }

    suspend fun decrementAndAssert(time: Int) {
      viewModel.decrementSleepTime()
      yield()
      assertDialogSleepTime(time)
    }

    decrementAndAssert(4)
    decrementAndAssert(3)
    decrementAndAssert(2)
    decrementAndAssert(1)

    decrementAndAssert(1)

    incrementAndAssert(2)
    incrementAndAssert(3)
  }

  @Test
  fun sleepTimerSettingFixedValue() = scope.runTest {
    viewModel.toggleSleepTimer()
    viewModel.onAcceptSleepTime(10)
    sleepTimerDataStore.data.first().duration shouldBe 5.minutes
    yield()
    verify(exactly = 1) {
      sleepTimer.enable(TimedWithDuration(10.minutes))
    }
    coVerify(exactly = 0) {
      bookmarkRepository.addBookmarkAtBookPosition(any(), any(), setBySleepTimer = true)
    }
  }

  @Test
  fun deactivateSleepTimer() = scope.runTest {
    viewModel.toggleSleepTimer()
    viewModel.onAcceptSleepTime(10)
    // the moon re-opens the sheet instead of dropping the timer under the finger
    viewModel.toggleSleepTimer()
    yield()
    verify(exactly = 1) { sleepTimer.enable(TimedWithDuration(10.minutes)) }
    verify(exactly = 0) { sleepTimer.disable() }
    viewModel.cancelSleepTimer()
    verify(exactly = 1) { sleepTimer.disable() }
    sleepTimer.state.value.shouldBeInstanceOf<SleepTimerState.Disabled>()
  }

  @Test
  fun `sleep timer sheet opens in off state when disabled and running state when active`() = scope.runTest {
    viewModel.toggleSleepTimer()
    yield()
    viewModel.dialogState.value shouldBe BookPlayDialogViewState.SleepTimer(SleepTimerViewState.Off(customSleepTime = 5))

    viewModel.onAcceptSleepTime(20)
    yield()
    viewModel.toggleSleepTimer()
    yield()
    viewModel.dialogState.value shouldBe BookPlayDialogViewState.SleepTimer(
      SleepTimerViewState.Running.WithDuration(remainingMinutes = 20),
    )

    viewModel.extendSleepTimer(15)
    yield()
    verify(exactly = 1) { sleepTimer.extend(15.minutes) }
    viewModel.dialogState.value shouldBe null
  }

  @Test
  fun `sleep timer sheet opens in running chapters state when end-of-chapter timer is active`() = scope.runTest {
    viewModel.onAcceptSleepAtEndOfChapter()
    yield()
    viewModel.toggleSleepTimer()
    yield()
    viewModel.dialogState.value shouldBe BookPlayDialogViewState.SleepTimer(
      SleepTimerViewState.Running.WithEndOfChapter(chaptersRemaining = 1),
    )

    viewModel.extendSleepTimerChapter()
    yield()
    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.EndOfChapter(2)) }
  }

  @Test
  fun onCurrentChapterClickShowsDialogWithCorrectState() = scope.runTest {
    viewModel.onCurrentChapterClick()
    yield()

    val dialogState = viewModel.dialogState.value
      .shouldBeInstanceOf<BookPlayDialogViewState.SelectChapterDialog>()

    dialogState.items.shouldContainExactly(
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 1,
        name = "Chapter Start",
        active = false,
        time = "0:00",
      ),
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 2,
        name = "Middle Section",
        active = false,
        time = "2:00",
      ),
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 3,
        name = "Final Section",
        active = false,
        time = "4:00",
      ),
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 4,
        name = "Chapter Start",
        active = false,
        time = "5:00",
      ),
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 5,
        name = "Middle Section",
        active = true,
        time = "7:00",
      ),
      BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
        number = 6,
        name = "Final Section",
        active = false,
        time = "9:00",
      ),
    )
  }

  @Test
  fun onChapterClickSetsPositionAndDismissesDialog() = scope.runTest {
    every { player.setPosition(any(), any(), any()) } just Runs

    viewModel.onCurrentChapterClick()
    yield()

    viewModel.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SelectChapterDialog>()

    viewModel.onChapterClick(number = 2)
    yield()

    // Verify player.setPosition was called with correct parameters
    // The second mark starts at 2 minutes position in the first chapter
    verify(exactly = 1) {
      player.setPosition(time = 2.minutes.inWholeMilliseconds, id = book.chapters.first().id, tag = ListeningEventType.GoToChapter)
    }

    viewModel.dialogState.value shouldBe null
  }

  @Test
  fun `scrubbing uses the live resolved chapter mark`() = scope.runTest {
    val liveBook = book.copy(
      content = book.content.copy(positionInChapter = 4.5.minutes.inWholeMilliseconds),
    )
    coEvery { currentBookResolver.book(book.id) } returns liveBook
    every { player.setPosition(any(), any(), any()) } just Runs

    viewModel.seekTo(30.seconds)
    yield()

    verify(exactly = 1) {
      player.setPosition(
        time = 4.5.minutes.inWholeMilliseconds,
        id = liveBook.currentChapter.id,
        tag = null,
      )
    }
  }

  @Test
  fun `overlay prefers live controller position`() {
    val persistedBook = book()
    val overlaidBook = persistedBook.overlay(
      LivePlaybackState(
        bookId = persistedBook.id,
        chapterId = persistedBook.chapters.first().id,
        positionMs = 1.minutes.inWholeMilliseconds,
        isPlaying = true,
        playbackSpeed = 1F,
      ),
    )

    overlaidBook.currentChapter.id shouldBe persistedBook.chapters.first().id
    overlaidBook.content.positionInChapter shouldBe 1.minutes.inWholeMilliseconds
  }

  @Test
  fun `viewState updates chapter name and played time from live playback state`() = scope.runTest {
    val persistedBook = book()
    val livePlaybackFlow = MutableStateFlow<LivePlaybackState?>(
      LivePlaybackState(
        bookId = persistedBook.id,
        chapterId = persistedBook.currentChapter.id,
        positionMs = persistedBook.content.positionInChapter,
        isPlaying = false,
        playbackSpeed = 1F,
      ),
    )
    val viewModel = viewModel(
      book = persistedBook,
      livePlaybackFlow = livePlaybackFlow,
    )

    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      awaitItem() shouldBe null
      awaitItem()!!.apply {
        chapterName shouldBe "Middle Section"
        playedTime shouldBe 30.seconds
      }

      livePlaybackFlow.value = LivePlaybackState(
        bookId = persistedBook.id,
        chapterId = persistedBook.chapters.first().id,
        positionMs = 4.minutes.inWholeMilliseconds + 45.seconds.inWholeMilliseconds,
        isPlaying = true,
        playbackSpeed = 1F,
      )

      val state = awaitItem()!!
      state.playing shouldBe true
      state.chapterName shouldBe "Final Section"
      state.playedTime shouldBe 45.seconds
    }
  }

  @Test
  fun `viewState falls back to manager play state when live playback is unavailable`() = scope.runTest {
    val viewModel = viewModel(
      livePlaybackFlow = MutableStateFlow(null),
      playStateFlow = MutableStateFlow(PlayStateManager.PlayState.Playing),
    )

    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      awaitItem() shouldBe null
      val state = awaitItem()!!
      state.playing shouldBe true
      state.playedTime shouldBe 30.seconds
    }
  }

  @Test
  fun `edit chapter names is visible for a multi-file book without embedded marks`() = scope.runTest {
    // Common case: one mp3 per chapter, no embedded chapter marks. markData is empty for every
    // chapter, but the editor still lists one synthesized mark per file, so the entry must show.
    val c1 = chapter().copy(markData = emptyList())
    val c2 = chapter().copy(markData = emptyList())
    val base = book()
    val multiFile = base.copy(
      content = base.content.copy(chapters = listOf(c1.id, c2.id), currentChapter = c1.id),
      chapters = listOf(c1, c2),
    )
    val viewModel = viewModel(book = multiFile)
    backgroundScope.launchMolecule(RecompositionMode.Immediate) {
      viewModel.viewState()
    }.test {
      var state = awaitItem()
      while (state == null) state = awaitItem()
      state.editChapterNamesVisible shouldBe true
    }
  }

  @Test
  fun `pinning a toolbar action persists it and stops at the cap`() = scope.runTest {
    val store = MemoryDataStore(PlaybackToolbarAction.DEFAULT)
    val viewModel = viewModel(toolbarActionsStore = store)

    viewModel.setToolbarAction(PlaybackToolbarAction.LISTENING_LOG, pinned = true)
    yield()
    store.data.first() shouldBe PlaybackToolbarAction.DEFAULT + PlaybackToolbarAction.LISTENING_LOG

    // Fifth pin is refused; four is all a compact app bar can take.
    viewModel.setToolbarAction(PlaybackToolbarAction.CHAPTER_FIX, pinned = true)
    yield()
    store.data.first() shouldBe PlaybackToolbarAction.DEFAULT + PlaybackToolbarAction.LISTENING_LOG

    viewModel.setToolbarAction(PlaybackToolbarAction.PLAYBACK_SPEED, pinned = false)
    yield()
    store.data.first() shouldBe setOf(
      PlaybackToolbarAction.BOOKMARKS,
      PlaybackToolbarAction.CHARACTER_LIST,
      PlaybackToolbarAction.LISTENING_LOG,
    )
  }

  @Test
  fun `customize toolbar opens its dialog and the view state carries the pinned set`() = scope.runTest {
    val store = MemoryDataStore(setOf(PlaybackToolbarAction.BOOKMARKS))
    val viewModel = viewModel(toolbarActionsStore = store)

    viewModel.onCustomizeToolbarClick()
    viewModel.dialogState.value shouldBe BookPlayDialogViewState.ToolbarActions

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      var state = awaitItem()
      while (state == null) state = awaitItem()
      state.toolbarActions shouldBe setOf(PlaybackToolbarAction.BOOKMARKS)
    }
  }

  @Test
  fun `character list visibility reflects persisted setting and defaults to hidden`() = scope.runTest {
    val store = MemoryDataStore(false)
    val viewModel = viewModel(showCharacterListStore = store)

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
      var state = awaitItem()
      while (state == null) state = awaitItem()
      state.showCharacterList shouldBe false

      store.updateData { true }
      awaitItem()?.showCharacterList shouldBe true
    }
  }

  private fun viewModel(
    book: Book = this.book,
    livePlaybackFlow: MutableStateFlow<LivePlaybackState?> = MutableStateFlow(null),
    playStateFlow: MutableStateFlow<PlayStateManager.PlayState> = MutableStateFlow(PlayStateManager.PlayState.Paused),
    toolbarActionsStore: MemoryDataStore<Set<PlaybackToolbarAction>> = MemoryDataStore(PlaybackToolbarAction.DEFAULT),
    showCharacterListStore: MemoryDataStore<Boolean> = MemoryDataStore(false),
    sleepStopStore: MemoryDataStore<SleepStop?> = MemoryDataStore(null),
    sleepTimerChainStore: MemoryDataStore<SleepTimerChain> = MemoryDataStore(SleepTimerChain.EMPTY),
    clock: Clock = Clock.fixed(Instant.parse("2026-12-07T23:00:00Z"), ZoneOffset.UTC),
    bookProvider: () -> Book = { book },
  ): BookPlayViewModel {
    return BookPlayViewModel(
      bookRepository = mockk {
        coEvery { get(book.id) } answers { bookProvider() }
        every { flow(book.id) } returns MutableStateFlow(book)
      },
      currentBookResolver = currentBookResolver,
      player = player.also {
        every { it.livePlaybackStateFlow(book.id) } returns livePlaybackFlow
      },
      sleepTimer = sleepTimer,
      playStateManager = mockk {
        every { flow } returns playStateFlow
        every { playState } returns playStateFlow.value
      },
      currentBookStoreId = MemoryDataStore(book.id),
      navigator = mockk(),
      bookmarkRepository = mockk(),
      characterRepo = mockk {
        every { characterCount(any()) } returns flowOf(0)
      },
      chapterNameOverrideRepo = mockk {
        every { overridesForBook(any()) } returns flowOf(emptyList())
      },
      volumeGainFormatter = VolumeGainFormatter(),
      batteryOptimization = mockk(),
      sleepTimerPreferenceStore = sleepTimerDataStore,
      sleepStopStore = sleepStopStore,
      sleepTimerChainStore = sleepTimerChainStore,
      seekTimeStore = MemoryDataStore(20),
      toolbarActionsStore = toolbarActionsStore,
      showCharacterListStore = showCharacterListStore,
      globalVolumeGainStore = globalVolumeGainStore,
      folderSync = folderSync,
      clock = clock,
      bookId = book.id,
      dispatcherProvider = DispatcherProvider(scope.coroutineContext, scope.coroutineContext, scope.coroutineContext),
    )
  }

  @Test
  fun `arming once and extending twice keeps a single start in the chain`() = scope.runTest {
    val clock = MutableClock(Instant.parse("2026-12-07T23:00:00Z"))
    val chainStore = MemoryDataStore(SleepTimerChain.EMPTY)
    val vm = viewModel(sleepTimerChainStore = chainStore, clock = clock)

    vm.onAcceptSleepTime(30)
    advanceUntilIdle()

    clock.advanceMinutes(25)
    vm.extendSleepTimer(15)
    clock.advanceMinutes(15)
    vm.extendSleepTimer(15)
    advanceUntilIdle()

    val entries = chainStore.data.first().forBook(book.id.value)
    entries.size shouldBe 1
    entries.single().armedMinutes shouldBe 30
    entries.single().atEpochMillis shouldBe Instant.parse("2026-12-07T23:00:00Z").toEpochMilli()
  }

  @Test
  fun `arming a second timer after the first finishes records two starts`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val chainStore = MemoryDataStore(SleepTimerChain.EMPTY)
    var currentBook = book.copy(content = book.content.copy(positionInChapter = 1_000L))
    val vm = viewModel(
      sleepTimerChainStore = chainStore,
      clock = clock,
      bookProvider = { currentBook },
    )

    vm.onAcceptSleepTime(30)
    advanceUntilIdle()

    // First timer runs to completion.
    clock.advanceMinutes(30)
    sleepTimer.disable()

    currentBook = book.copy(content = book.content.copy(positionInChapter = 3_500L))
    vm.onAcceptSleepTime(20)
    advanceUntilIdle()

    val entries = chainStore.data.first().forBook(book.id.value)
    entries.map { it.positionMs } shouldContainExactly listOf(1_000L, 3_500L)
    entries.map { it.armedMinutes } shouldContainExactly listOf(30, 20)
  }

  @Test
  fun `arming after cancelling records two starts and morning dialog lets user choose`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val chainStore = MemoryDataStore(SleepTimerChain.EMPTY)
    val stopStore = MemoryDataStore<SleepStop?>(null)
    var currentBook = book.copy(content = book.content.copy(positionInChapter = 1_000L))
    val vm = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
      bookProvider = { currentBook },
    )

    // Case 3: arm 30m, cancel/suspend, arm 20m later -> two starts.
    vm.onAcceptSleepTime(30)
    advanceUntilIdle()
    vm.cancelSleepTimer()

    clock.advanceMinutes(40)
    currentBook = book.copy(content = book.content.copy(positionInChapter = 4_000L))
    vm.onAcceptSleepTime(20)
    advanceUntilIdle()

    chainStore.data.first().forBook(book.id.value).map { it.positionMs } shouldContainExactly listOf(1_000L, 4_000L)

    // Next morning (>4 hours later): dialog lists both starts and choosing one seeks there and clears the chain.
    val stopAt = clock.millis() + 15 * 60_000L
    stopStore.updateData {
      SleepStop(
        runId = 1L,
        bookId = book.id.value,
        chapterId = book.chapters[0].id.value,
        floorPositionMs = 5_000L,
        stoppedChapterId = book.chapters[0].id.value,
        stoppedPositionMs = 7_000L,
        atEpochMillis = stopAt,
      )
    }
    clock.advanceMinutes(6 * 60)

    val morningVm = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
      bookProvider = { currentBook },
    )
    advanceUntilIdle()

    val resume = morningVm.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SleepResume>()
    resume.starts.map { it.positionMs } shouldContainExactly listOf(1_000L, 4_000L)
    resume.starts.map { it.armedMinutes } shouldContainExactly listOf(30, 20)

    morningVm.restoreSleepStart(resume.starts[1])
    advanceUntilIdle()

    verify(exactly = 1) { player.setPosition(time = 4_000L, id = book.currentChapter.id) }
    stopStore.data.first() shouldBe null
    chainStore.data.first() shouldBe SleepTimerChain.EMPTY
  }

  @Test
  fun `new day clears stale chain and restartBookAfterSleep seeks to chapter zero`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val chainStore = MemoryDataStore(
      SleepTimerChain(
        listOf(
          SleepTimerStart(
            bookId = book.id.value,
            chapterId = book.chapters[0].id.value,
            positionMs = 2_000L,
            atEpochMillis = nightStart.toEpochMilli(),
            armedMinutes = 30,
          ),
        ),
      ),
    )
    clock.advanceMinutes(5 * 60)

    val nextDayVm = viewModel(sleepTimerChainStore = chainStore, clock = clock)
    advanceUntilIdle()

    chainStore.data.first() shouldBe SleepTimerChain.EMPTY

    nextDayVm.restartBookAfterSleep()
    advanceUntilIdle()

    verify(exactly = 1) { player.setPosition(time = 0L, id = book.chapters[0].id) }
  }

  @Test
  fun `keeping sleep progress restores the stopped position and clears the night`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val stopStore = MemoryDataStore<SleepStop?>(null)
    val chainStore = MemoryDataStore(
      SleepTimerChain(
        listOf(
          SleepTimerStart(
            bookId = book.id.value,
            chapterId = book.chapters[0].id.value,
            positionMs = 5_000L,
            atEpochMillis = nightStart.toEpochMilli(),
            armedMinutes = 30,
          ),
        ),
      ),
    )
    stopStore.updateData {
      SleepStop(
        runId = 1L,
        bookId = book.id.value,
        chapterId = book.chapters[0].id.value,
        floorPositionMs = 5_000L,
        stoppedPositionMs = 7_000L,
        stoppedChapterId = book.chapters[1].id.value,
        atEpochMillis = nightStart.toEpochMilli(),
      )
    }
    clock.advanceMinutes(6 * 60)

    val vm = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
    )
    advanceUntilIdle()
    val resume = vm.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SleepResume>()
    resume.floorPositionMs shouldBe 5_000L
    resume.stoppedPositionMs shouldBe 7_000L
    resume.stoppedChapterId shouldBe book.chapters[1].id

    vm.keepSleepProgress()
    // The seek to the stopped spot happens before the stores are cleared and the dialog closes.
    verify(exactly = 1) { player.setPosition(time = 7_000L, id = book.chapters[1].id) }
    advanceUntilIdle()

    stopStore.data.first() shouldBe null
    chainStore.data.first() shouldBe SleepTimerChain.EMPTY
    vm.dialogState.value shouldBe null
  }

  @Test
  fun `keeping sleep progress falls back to the floor without a reported tail position`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val stopStore = MemoryDataStore<SleepStop?>(
      SleepStop(
        runId = 1L,
        bookId = book.id.value,
        chapterId = book.chapters[0].id.value,
        floorPositionMs = 5_000L,
        atEpochMillis = nightStart.toEpochMilli(),
      ),
    )
    clock.advanceMinutes(6 * 60)

    val vm = viewModel(sleepStopStore = stopStore, clock = clock)
    advanceUntilIdle()
    vm.keepSleepProgress()
    advanceUntilIdle()

    verify(exactly = 1) { player.setPosition(time = 5_000L, id = book.chapters[0].id) }
    stopStore.data.first() shouldBe null
  }

  @Test
  fun `dismissing the morning prompt leaves the night pending so it can reappear`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val stop = SleepStop(
      runId = 1L,
      bookId = book.id.value,
      chapterId = book.chapters[0].id.value,
      floorPositionMs = 5_000L,
      stoppedPositionMs = 7_000L,
      stoppedChapterId = book.chapters[1].id.value,
      atEpochMillis = nightStart.toEpochMilli(),
    )
    val chain = SleepTimerChain(
      listOf(
        SleepTimerStart(
          bookId = book.id.value,
          chapterId = book.chapters[0].id.value,
          positionMs = 5_000L,
          atEpochMillis = nightStart.toEpochMilli(),
          armedMinutes = 30,
        ),
      ),
    )
    val stopStore = MemoryDataStore<SleepStop?>(stop)
    val chainStore = MemoryDataStore(chain)
    clock.advanceMinutes(6 * 60)

    val vm = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
    )
    advanceUntilIdle()
    vm.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SleepResume>()

    vm.dismissSleepResume()
    vm.dialogState.value shouldBe null
    stopStore.data.first() shouldBe stop
    chainStore.data.first() shouldBe chain
    verify(exactly = 0) { player.setPosition(any(), any(), any()) }

    val reopened = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
    )
    advanceUntilIdle()
    reopened.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SleepResume>()
  }

  @Test
  fun `a sleep stop older than a day is cleared without asking`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val stopStore = MemoryDataStore<SleepStop?>(
      SleepStop(
        runId = 1L,
        bookId = book.id.value,
        chapterId = book.chapters[0].id.value,
        floorPositionMs = 5_000L,
        stoppedPositionMs = 7_000L,
        stoppedChapterId = book.chapters[1].id.value,
        atEpochMillis = nightStart.toEpochMilli(),
      ),
    )
    val chainStore = MemoryDataStore(
      SleepTimerChain(
        listOf(
          SleepTimerStart(
            bookId = book.id.value,
            chapterId = book.chapters[0].id.value,
            positionMs = 5_000L,
            atEpochMillis = nightStart.toEpochMilli(),
            armedMinutes = 30,
          ),
        ),
      ),
    )
    clock.advanceMinutes(25 * 60)

    val vm = viewModel(
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
    )
    advanceUntilIdle()

    vm.dialogState.value shouldBe null
    stopStore.data.first() shouldBe null
    chainStore.data.first() shouldBe SleepTimerChain.EMPTY
    verify(exactly = 0) { player.setPosition(any(), any(), any()) }
  }

  @Test
  fun `playback after the timer stopped clears the morning prompt`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val playedBook = book(lastPlayedAtMillis = nightStart.toEpochMilli() + 60_000L)
    val stopStore = MemoryDataStore<SleepStop?>(
      SleepStop(
        runId = 1L,
        bookId = playedBook.id.value,
        chapterId = playedBook.chapters[0].id.value,
        floorPositionMs = 5_000L,
        stoppedPositionMs = 7_000L,
        stoppedChapterId = playedBook.chapters[1].id.value,
        atEpochMillis = nightStart.toEpochMilli(),
      ),
    )
    clock.advanceMinutes(6 * 60)

    val vm = viewModel(
      book = playedBook,
      sleepStopStore = stopStore,
      clock = clock,
      bookProvider = { playedBook },
    )
    advanceUntilIdle()

    vm.dialogState.value shouldBe null
    stopStore.data.first() shouldBe null
    verify(exactly = 0) { player.setPosition(any(), any(), any()) }
  }

  @Test
  fun `morning resume starts carry the chapter name`() = scope.runTest {
    val nightStart = Instant.parse("2026-12-07T23:00:00Z")
    val clock = MutableClock(nightStart)
    val namedBook = book().let { base ->
      base.copy(
        chapters = base.chapters.mapIndexed { index, chapter ->
          chapter.copy(name = if (index == 0) "Opening" else "Closing")
        },
      )
    }
    val stopStore = MemoryDataStore<SleepStop?>(null)
    val chainStore = MemoryDataStore(SleepTimerChain.EMPTY)
    val vm = viewModel(
      book = namedBook,
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
      bookProvider = { namedBook },
    )

    vm.onAcceptSleepTime(30)
    advanceUntilIdle()
    stopStore.updateData {
      SleepStop(
        runId = 1L,
        bookId = namedBook.id.value,
        chapterId = namedBook.chapters[0].id.value,
        floorPositionMs = 5_000L,
        stoppedPositionMs = 7_000L,
        stoppedChapterId = namedBook.chapters[1].id.value,
        atEpochMillis = clock.millis(),
      )
    }
    clock.advanceMinutes(6 * 60)

    val morning = viewModel(
      book = namedBook,
      sleepStopStore = stopStore,
      sleepTimerChainStore = chainStore,
      clock = clock,
      bookProvider = { namedBook },
    )
    advanceUntilIdle()

    val resume = morning.dialogState.value.shouldBeInstanceOf<BookPlayDialogViewState.SleepResume>()
    resume.starts.single().chapterName shouldBe "Closing"
    resume.stoppedChapterName shouldBe "Closing"
    resume.stoppedPositionMs shouldBe 7_000L
  }
}

private class MutableClock(private var current: Instant) : Clock() {
  fun advanceMinutes(minutes: Long) {
    current = current.plusSeconds(minutes * 60)
  }

  override fun getZone(): ZoneId = ZoneOffset.UTC

  override fun withZone(zone: ZoneId): Clock = this

  override fun instant(): Instant = current
}

private fun book(
  name: String = "TestBook",
  lastPlayedAtMillis: Long = 0L,
  addedAtMillis: Long = 0L,
): Book {
  val chapters = listOf(
    chapter(),
    chapter(),
  )
  return Book(
    content = BookContent(
      author = UUID.randomUUID().toString(),
      name = name,
      positionInChapter = 2.5.minutes.inWholeMilliseconds,
      playbackSpeed = 1F,
      addedAt = Instant.ofEpochMilli(addedAtMillis),
      chapters = chapters.map { it.id },
      cover = null,
      currentChapter = chapters[1].id,
      isActive = true,
      lastPlayedAt = Instant.ofEpochMilli(lastPlayedAtMillis),
      skipSilence = false,
      id = BookId(UUID.randomUUID().toString()),
      gain = 0F,
      genre = null,
      narrator = null,
      series = null,
      part = null,
    ),
    chapters = chapters,
  )
}

private fun chapter(): Chapter {
  return Chapter(
    id = ChapterId("http://${UUID.randomUUID()}"),
    duration = 5.minutes.inWholeMilliseconds,
    fileLastModified = Instant.EPOCH,
    markData = listOf(
      MarkData(startMs = 0L, name = "Chapter Start"),
      MarkData(startMs = 2.minutes.inWholeMilliseconds, name = "Middle Section"),
      MarkData(startMs = 4.minutes.inWholeMilliseconds, name = "Final Section"),
    ),
    name = "name",
  )
}
