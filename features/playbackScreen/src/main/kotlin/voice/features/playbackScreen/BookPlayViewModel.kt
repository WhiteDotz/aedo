package voice.features.playbackScreen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.common.RetainedViewModel
import voice.core.common.resolveChapterName
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.ListeningEventType
import voice.core.data.PlaybackToolbarAction
import voice.core.data.byMarkKey
import voice.core.data.durationMs
import voice.core.data.markForPosition
import voice.core.data.repo.BookCharacterRepo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.BookmarkRepo
import voice.core.data.repo.ChapterNameOverrideRepo
import voice.core.data.sleeptimer.SleepStop
import voice.core.data.sleeptimer.SleepTimerChain
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepTimerStart
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.GlobalVolumeGainStore
import voice.core.data.store.PlaybackToolbarActionsStore
import voice.core.data.store.SeekTimeStore
import voice.core.data.store.ShowCharacterListStore
import voice.core.data.store.SleepStopStore
import voice.core.data.store.SleepTimerChainStore
import voice.core.data.store.SleepTimerPreferenceStore
import voice.core.foldersync.FolderSync
import voice.core.foldersync.PendingTakeOver
import voice.core.logging.api.Logger
import voice.core.playback.CurrentBookResolver
import voice.core.playback.PlayerController
import voice.core.playback.misc.Decibel
import voice.core.playback.misc.VolumeGain
import voice.core.playback.overlay
import voice.core.playback.playstate.PlayStateManager
import voice.core.sleeptimer.SleepTimer
import voice.core.sleeptimer.SleepTimerMode
import voice.core.sleeptimer.SleepTimerMode.TimedWithDuration
import voice.core.sleeptimer.SleepTimerState
import voice.core.ui.ImmutableFile
import voice.core.ui.formatTime
import voice.features.playbackScreen.batteryOptimization.BatteryOptimization
import voice.features.sleepTimer.SleepTimerViewState
import voice.navigation.Destination
import voice.navigation.Navigator
import java.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@AssistedInject
class BookPlayViewModel(
  private val bookRepository: BookRepository,
  private val currentBookResolver: CurrentBookResolver,
  private val player: PlayerController,
  private val sleepTimer: SleepTimer,
  private val playStateManager: PlayStateManager,
  @CurrentBookStore
  private val currentBookStoreId: DataStore<BookId?>,
  private val navigator: Navigator,
  private val bookmarkRepository: BookmarkRepo,
  private val characterRepo: BookCharacterRepo,
  private val chapterNameOverrideRepo: ChapterNameOverrideRepo,
  private val volumeGainFormatter: VolumeGainFormatter,
  private val batteryOptimization: BatteryOptimization,
  dispatcherProvider: DispatcherProvider,
  @SleepTimerPreferenceStore
  private val sleepTimerPreferenceStore: DataStore<SleepTimerPreference>,
  @SleepStopStore
  private val sleepStopStore: DataStore<SleepStop?>,
  @SleepTimerChainStore
  private val sleepTimerChainStore: DataStore<SleepTimerChain>,
  @SeekTimeStore
  private val seekTimeStore: DataStore<Int>,
  @PlaybackToolbarActionsStore
  private val toolbarActionsStore: DataStore<Set<PlaybackToolbarAction>>,
  @ShowCharacterListStore
  private val showCharacterListStore: DataStore<Boolean>,
  @GlobalVolumeGainStore
  private val globalVolumeGainStore: DataStore<Float?>,
  private val folderSync: FolderSync,
  private val clock: Clock,
  @Assisted
  private val bookId: BookId,
) : RetainedViewModel(MainScope(dispatcherProvider)) {

  private val _viewEffects = MutableSharedFlow<BookPlayViewEffect>(extraBufferCapacity = 1)
  internal val viewEffects: Flow<BookPlayViewEffect> get() = _viewEffects

  private val _takeOverNotice = MutableStateFlow<TakeOverNotice?>(null)

  /** A jump to another device's place that the screen still has to announce (state, not an effect: it can happen during init). */
  internal val takeOverNotice: StateFlow<TakeOverNotice?> = _takeOverNotice.asStateFlow()

  private val _dialogState = mutableStateOf<BookPlayDialogViewState?>(null)
  internal val dialogState: State<BookPlayDialogViewState?> get() = _dialogState

  init {
    scope.launch {
      player.pauseIfCurrentBookDifferentFrom(bookId)
      currentBookStoreId.updateData { bookId }
      applyPendingTakeOver()
      askAboutLastSleep()
    }
  }

  /** A place another device reached while this book sat paused here is applied now, with a notice and undo. */
  private suspend fun applyPendingTakeOver() {
    val taken = folderSync.applyPending(bookId) ?: return
    val book = bookRepository.get(bookId)
    val chapterIndex = book?.chapters?.indexOfFirst { it.id == taken.to.chapterId } ?: -1
    val chapter = book?.chapters?.getOrNull(chapterIndex)
    val mark = chapter?.markForPosition(taken.to.positionInChapter)
    // numbered the way the player shows chapters: marks across all files, position inside the mark
    val number = if (book != null && chapter != null && mark != null) {
      book.chapters.take(chapterIndex).sumOf { it.chapterMarks.count() } + chapter.chapterMarks.indexOf(mark) + 1
    } else {
      1
    }
    _takeOverNotice.value = TakeOverNotice(
      taken,
      chapterNumber = number.coerceAtLeast(1),
      position = taken.to.positionInChapter - (mark?.startMs ?: 0L),
    )
  }

  fun takeOverNoticeShown() {
    _takeOverNotice.value = null
  }

  fun undoTakeOver(taken: PendingTakeOver) {
    scope.launch { folderSync.undo(taken) }
  }

  /**
   * The night after a sleep timer ran into its tail, the saved position is deliberately the last
   * spot that counted, not where the audio stopped. Ask once which one to keep — but only hours
   * later: opening the book again at 2 a.m. is not a "good morning".
   */
  private suspend fun askAboutLastSleep() {
    val now = clock.millis()
    val stop = sleepStopStore.data.first()
    if (stop == null) {
      // A new day started without a pending morning dialog: close any stale chain from yesterday.
      val chain = sleepTimerChainStore.data.first()
      if (chain.isStaleAt(now)) {
        sleepTimerChainStore.updateData { SleepTimerChain.EMPTY }
      }
      return
    }
    if (now - stop.atEpochMillis > SLEEP_RESUME_MAX_AGE_MS) {
      clearSleepResumeStores()
      return
    }
    if (stop.bookId != bookId.value) return
    val book = bookRepository.get(bookId)
    // Playback after the timer stopped means the listener already moved on: the morning prompt
    // must not send them backwards to a stale night.
    if (book != null && book.content.lastPlayedAt.toEpochMilli() > stop.atEpochMillis) {
      clearSleepResumeStores()
      return
    }
    if (now - stop.atEpochMillis < SLEEP_RESUME_MIN_AGE_MS) return
    if (book == null) return
    val chapterById = book.chapters.associateBy { it.id.value }
    val chapter = chapterById[stop.chapterId] ?: return
    val stoppedChapter = stop.stoppedChapterId?.let { chapterById[it] } ?: chapter
    val starts = sleepTimerChainStore.data.first()
      .forBook(bookId.value)
      .mapNotNull { saved ->
        val startChapter = chapterById[saved.chapterId] ?: return@mapNotNull null
        BookPlayDialogViewState.SleepResume.StartOption(
          chapterId = startChapter.id,
          chapterName = startChapter.name,
          positionMs = saved.positionMs,
          armedMinutes = saved.armedMinutes,
          atEpochMillis = saved.atEpochMillis,
        )
      }
    _dialogState.value = BookPlayDialogViewState.SleepResume(
      chapterId = chapter.id,
      floorPositionMs = stop.floorPositionMs,
      chapterName = chapter.name,
      asleepAtEpochMillis = stop.atEpochMillis,
      starts = starts,
      stoppedPositionMs = stop.stoppedPositionMs,
      stoppedChapterId = stoppedChapter.id,
      stoppedChapterName = stoppedChapter.name,
    )
  }

  /** Back/scrim dismissal decides nothing: the pending night stays so the prompt can come back. */
  internal fun dismissSleepResume() {
    dismissDialog()
  }

  /**
   * "I heard it all": the audio keeps the place it actually reached (deep in the tail), and the
   * night's chain closes.
   */
  internal fun keepSleepProgress() {
    val resume = _dialogState.value as? BookPlayDialogViewState.SleepResume
    if (resume != null) {
      player.setPosition(
        time = resume.stoppedPositionMs ?: resume.floorPositionMs,
        id = resume.stoppedChapterId ?: resume.chapterId,
      )
    }
    scope.launch {
      clearSleepResumeStores()
      dismissDialog()
    }
  }

  /** "Back to my last awake spot": undo the tail nobody remembers hearing, and close the chain. */
  internal fun goBackToSleepFloor(dialog: BookPlayDialogViewState.SleepResume) {
    player.setPosition(time = dialog.floorPositionMs, id = dialog.chapterId)
    clearSleepResumeState()
    dismissDialog()
  }

  /** Returns to a specific timer start chosen from the night's chain, and closes the chain. */
  internal fun restoreSleepStart(start: BookPlayDialogViewState.SleepResume.StartOption) {
    player.setPosition(time = start.positionMs, id = start.chapterId)
    clearSleepResumeState()
    dismissDialog()
  }

  /** "Start book over": returns to the very beginning of the book and closes the night's chain. */
  internal fun restartBookAfterSleep() {
    scope.launch {
      val firstChapter = bookRepository.get(bookId)?.chapters?.firstOrNull()
      if (firstChapter != null) {
        player.setPosition(time = 0L, id = firstChapter.id)
      }
      sleepStopStore.updateData { null }
      sleepTimerChainStore.updateData { SleepTimerChain.EMPTY }
    }
    dismissDialog()
  }

  private fun clearSleepResumeState() {
    scope.launch { clearSleepResumeStores() }
  }

  private suspend fun clearSleepResumeStores() {
    sleepStopStore.updateData { null }
    sleepTimerChainStore.updateData { SleepTimerChain.EMPTY }
  }

  @Composable
  fun viewState(): BookPlayViewState? {
    val persistedBook = remember(bookId) {
      bookRepository.flow(bookId).filterNotNull()
    }.collectAsState(initial = null).value ?: return null

    val livePlaybackState = remember(bookId) { player.livePlaybackStateFlow(bookId) }
      .collectAsState(null).value
    val managerPlayState by remember {
      playStateManager.flow
    }.collectAsState()

    val book = if (livePlaybackState != null) {
      persistedBook.overlay(livePlaybackState)
    } else {
      persistedBook
    }
    val isPlaying = livePlaybackState?.isPlaying ?: (managerPlayState == PlayStateManager.PlayState.Playing)

    val characterCount by remember { characterRepo.characterCount(bookId) }.collectAsState(initial = 0)
    // Held until the store answers so a customised toolbar never flashes the default set first.
    val toolbarActions = remember { toolbarActionsStore.data }.collectAsState(initial = null).value
      ?: return null
    val showCharacterList by remember { showCharacterListStore.data }.collectAsState(initial = false)

    val currentMark = book.currentChapter.markForPosition(book.content.positionInChapter)
    val positionInCurrentMark = if (isPlaying && currentMark.durationMs > 0) {
      val relativePosition = book.content.positionInChapter - currentMark.startMs
      relativePosition.coerceIn(0L, currentMark.durationMs)
    } else {
      book.content.positionInChapter - currentMark.startMs
    }

    val sleepTime = remember { sleepTimer.state }.collectAsState().value
    val sleepStop = remember { sleepStopStore.data }.collectAsState(initial = null).value
    val seekSeconds by remember { seekTimeStore.data }.collectAsState(initial = 20)
    // Two marks on the slider: where the saved position is (what was really listened) and where the sleep
    // timer stopped (what probably was not). Both only make sense while the section shown is the same one.
    val shownChapterId = book.currentChapter.id
    val listenedFraction = if (persistedBook.content.currentChapter == shownChapterId && currentMark.durationMs > 0) {
      ((persistedBook.content.positionInChapter - currentMark.startMs).toFloat() / currentMark.durationMs)
        .coerceIn(0f, 1f)
    } else {
      null
    }
    val timerFraction = sleepStop
      ?.takeIf { it.bookId == bookId.value && it.stoppedChapterId == shownChapterId.value }
      ?.stoppedPositionMs
      ?.takeIf { currentMark.durationMs > 0 }
      ?.let { ((it - currentMark.startMs).toFloat() / currentMark.durationMs).coerceIn(0f, 1f) }
    val hasMoreThanOneChapter = book.chapters.sumOf { it.chapterMarks.count() } > 1

    val overrides by remember(persistedBook.content.id) {
      chapterNameOverrideRepo.overridesForBook(persistedBook.content.id)
    }.collectAsState(emptyList())
    val overrideMap = overrides.byMarkKey()
    val offset = persistedBook.content.chapterNameOffset
    val currentOverride = overrideMap[Pair(book.currentChapter.id.value, currentMark.startMs)]
    val chapterName = resolveChapterName(currentMark.name ?: "", offset, currentOverride)

    return BookPlayViewState(
      sleepTimerState = sleepTime.toViewState(),
      playing = isPlaying,
      title = book.content.name,
      showPreviousNextButtons = hasMoreThanOneChapter,
      chapterName = chapterName.takeIf { hasMoreThanOneChapter },
      duration = currentMark.durationMs.milliseconds,
      playedTime = positionInCurrentMark.milliseconds,
      cover = book.content.cover?.let(::ImmutableFile),
      skipSilence = book.content.skipSilence,
      characterCount = characterCount,
      // Gate on chapter MARKS (what the editor actually lists), not raw markData — otherwise the
      // entry is hidden for the common one-file-per-chapter book whose files carry no embedded marks.
      editChapterNamesVisible = hasMoreThanOneChapter,
      toolbarActions = toolbarActions,
      listenedFraction = listenedFraction,
      timerFraction = timerFraction,
      seekSeconds = seekSeconds,
      showCharacterList = showCharacterList,
    )
  }

  fun onCustomizeToolbarClick() {
    _dialogState.value = BookPlayDialogViewState.ToolbarActions
  }

  fun setToolbarAction(
    action: PlaybackToolbarAction,
    pinned: Boolean,
  ) {
    scope.launch {
      toolbarActionsStore.updateData { current ->
        when {
          !pinned -> current - action
          current.size >= PlaybackToolbarAction.MAX_PINNED -> current
          else -> current + action
        }
      }
    }
  }

  fun dismissDialog() {
    Logger.d("dismissDialog")
    _dialogState.value = null
  }

  fun incrementSleepTime() {
    updateSleepTimeViewState {
      val customTime = it.customSleepTime
      // The +/- controls auto-repeat while held; without a cap a stuck long-press sets an
      // arbitrarily large timer (decrement already clamps at 1).
      val newTime = (customTime + 1).coerceAtMost(MAX_SLEEP_TIME_MINUTES)
      sleepTimerPreferenceStore.updateData { preference -> preference.copy(duration = newTime.minutes) }
      SleepTimerViewState.Off(newTime, it.chapterCount)
    }
  }

  fun decrementSleepTime() {
    updateSleepTimeViewState {
      val customTime = it.customSleepTime
      val newTime = (customTime - 1).coerceAtLeast(1)
      sleepTimerPreferenceStore.updateData { preference ->
        preference.copy(duration = newTime.minutes)
      }
      SleepTimerViewState.Off(newTime, it.chapterCount)
    }
  }

  fun incrementChapterCount() {
    updateSleepTimeViewState {
      val newCount = it.chapterCount + 1
      sleepTimerPreferenceStore.updateData { preference ->
        preference.copy(chaptersCount = newCount)
      }
      SleepTimerViewState.Off(it.customSleepTime, newCount)
    }
  }

  fun decrementChapterCount() {
    updateSleepTimeViewState {
      val newCount = (it.chapterCount - 1).coerceAtLeast(1)
      sleepTimerPreferenceStore.updateData { preference ->
        preference.copy(chaptersCount = newCount)
      }
      SleepTimerViewState.Off(it.customSleepTime, newCount)
    }
  }

  fun onAcceptSleepTime(time: Int) {
    updateSleepTimeViewState {
      rememberTimerStart(armedMinutes = time)
      sleepTimer.enable(TimedWithDuration(time.minutes))
      null
    }
  }

  /**
   * Appends the current listening spot to the night's sleep-timer chain so the morning prompt can
   * list every separate timer armed during the night and let the listener pick one.
   */
  private suspend fun rememberTimerStart(armedMinutes: Int) {
    val content = bookRepository.get(bookId)?.content ?: return
    val start = SleepTimerStart(
      bookId = bookId.value,
      chapterId = content.currentChapter.value,
      positionMs = content.positionInChapter,
      atEpochMillis = clock.millis(),
      armedMinutes = armedMinutes,
    )
    sleepTimerChainStore.updateData { chain -> chain.recordStart(start) }
  }

  fun onAcceptSleepAtEndOfChapter() {
    updateSleepTimeViewState {
      sleepTimer.enable(SleepTimerMode.EndOfChapter(it.chapterCount))
      null
    }
  }

  private fun updateSleepTimeViewState(update: suspend (SleepTimerViewState.Off) -> SleepTimerViewState.Off?) {
    scope.launch {
      val current = dialogState.value
      val currentOff = (current as? BookPlayDialogViewState.SleepTimer)?.viewState as? SleepTimerViewState.Off
      val updated: SleepTimerViewState? = if (currentOff != null) {
        update(currentOff)
      } else {
        val pref = sleepTimerPreferenceStore.data.first()
        update(
          SleepTimerViewState.Off(
            customSleepTime = pref.duration.inWholeMinutes.toInt(),
            chapterCount = pref.chaptersCount,
          ),
        )
      }
      _dialogState.value = updated?.let(BookPlayDialogViewState::SleepTimer)
    }
  }

  fun onPlaybackSpeedChanged(speed: Float) {
    _dialogState.value = BookPlayDialogViewState.SpeedDialog(speed)
    scope.launch {
      player.setSpeed(speed)
    }
  }

  fun onVolumeGainChanged(
    gain: Decibel,
    remember: Boolean = (_dialogState.value as? BookPlayDialogViewState.VolumeGainDialog)?.remember == true,
  ) {
    _dialogState.value = volumeGainDialogViewState(gain, remember)
    player.setGain(gain, remember)
  }

  fun next() {
    scope.launch {
      player.next()
    }
  }

  fun previous() {
    scope.launch {
      player.previous()
    }
  }

  fun playPause() {
    scope.launch {
      val snapshot = player.currentPlaybackSnapshot() ?: return@launch
      val (playingId, isPlaying) = snapshot
      val willPlay = !(playingId == bookId && isPlaying)
      if (willPlay) {
        applyPendingTakeOver()
        if (batteryOptimization.shouldRequest()) {
          _viewEffects.tryEmit(BookPlayViewEffect.RequestIgnoreBatteryOptimization)
          batteryOptimization.onBatteryOptimizationsRequested()
        }
      }
      player.playPauseForBook(bookId)
    }
  }

  fun rewind() {
    scope.launch {
      player.rewind()
    }
  }

  fun onSkipAmountClick() {
    _dialogState.value = BookPlayDialogViewState.SkipAmount
  }

  fun setSkipSeconds(seconds: Int) {
    scope.launch { seekTimeStore.updateData { seconds.coerceIn(MIN_SKIP_SECONDS, MAX_SKIP_SECONDS) } }
  }

  fun fastForward() {
    scope.launch {
      player.fastForward()
    }
  }

  fun onCloseClick() {
    navigator.goBack()
  }

  fun onEditChapterNamesClick() {
    scope.launch {
      val book = currentBook() ?: return@launch
      navigator.goTo(Destination.ChapterEditor(book.content.id))
    }
  }

  fun onCurrentChapterClick() {
    scope.launch {
      val book = currentBook() ?: return@launch
      val offset = book.content.chapterNameOffset
      val overrideList = chapterNameOverrideRepo.overridesForBook(book.content.id).first()
      val overrideMap = overrideList.byMarkKey()
      _dialogState.value = BookPlayDialogViewState.SelectChapterDialog(
        items = book.chapters.flatMapIndexed { chapterIndex, chapter ->
          chapter.chapterMarks.mapIndexed { markIndex, chapterMark ->
            val previousChapters = book.chapters.take(chapterIndex)
            val override = overrideMap[Pair(chapter.id.value, chapterMark.startMs)]
            BookPlayDialogViewState.SelectChapterDialog.ItemViewState(
              number = previousChapters.sumOf { it.chapterMarks.count() } + markIndex + 1,
              name = resolveChapterName(chapterMark.name ?: "", offset, override),
              active = chapterMark == book.currentMark && chapter == book.currentChapter,
              time = formatTime(previousChapters.sumOf { it.duration } + chapterMark.startMs),
            )
          }
        },
      )
    }
  }

  fun onChapterClick(number: Int) {
    scope.launch {
      val book = currentBook() ?: return@launch
      var currentIndex = -1
      book.chapters.forEach { chapter ->
        chapter.chapterMarks.forEach { mark ->
          currentIndex++
          if (currentIndex == number - 1) {
            player.setPosition(mark.startMs, chapter.id, tag = ListeningEventType.GoToChapter)
            _dialogState.value = null
            return@launch
          }
        }
      }
    }
  }

  fun onPlaybackSpeedIconClick() {
    scope.launch {
      val playbackSpeed = currentBook()?.content?.playbackSpeed ?: return@launch
      _dialogState.value = BookPlayDialogViewState.SpeedDialog(playbackSpeed)
    }
  }

  fun onVolumeGainIconClick() {
    scope.launch {
      player.awaitGainChanges()
      // Wait behind queued saves, including those from another playback screen.
      val globalGain = globalVolumeGainStore.updateData { it }
      val content = currentBook()?.content ?: return@launch
      _dialogState.value = volumeGainDialogViewState(Decibel(globalGain ?: content.gain), globalGain != null)
    }
  }

  private fun volumeGainDialogViewState(
    gain: Decibel,
    remember: Boolean,
  ): BookPlayDialogViewState.VolumeGainDialog {
    return BookPlayDialogViewState.VolumeGainDialog(
      gain = gain,
      maxGain = VolumeGain.MAX_GAIN,
      valueFormatted = volumeGainFormatter.format(gain),
      remember = remember,
    )
  }

  fun onBookmarkClick() {
    navigator.goTo(Destination.Bookmarks(bookId))
  }

  fun onListeningLogClick() {
    navigator.goTo(Destination.ListeningLog(bookId))
  }

  fun onCharacterListClick() {
    navigator.goTo(Destination.CharacterList(bookId))
  }

  fun onBookmarkLongClick() {
    scope.launch {
      val book = currentBook() ?: return@launch
      bookmarkRepository.addBookmarkAtBookPosition(
        book = book,
        title = null,
        setBySleepTimer = false,
      )
      _viewEffects.tryEmit(BookPlayViewEffect.BookmarkAdded)
    }
  }

  fun seekTo(position: Duration) {
    scope.launch {
      val book = currentBook() ?: return@launch
      val currentChapter = book.currentChapter
      val currentMark = currentChapter.markForPosition(book.content.positionInChapter)
      player.setPosition(currentMark.startMs + position.inWholeMilliseconds, currentChapter.id)
    }
  }

  fun toggleSleepTimer() {
    scope.launch {
      Logger.d("toggleSleepTimer while active=${sleepTimer.state.value}")
      // Tapping the moon never cancels: cancelling lives inside the sheet, next to "add more time", so a
      // second tap cannot silently drop the timer the listener armed.
      val viewState: SleepTimerViewState = when (val active = sleepTimer.state.value) {
        SleepTimerState.Disabled -> {
          val pref = sleepTimerPreferenceStore.data.first()
          SleepTimerViewState.Off(
            customSleepTime = pref.duration.inWholeMinutes.toInt(),
            chapterCount = pref.chaptersCount,
          )
        }
        is SleepTimerState.Enabled.WithDuration -> SleepTimerViewState.Running.WithDuration(
          remainingMinutes = ((active.leftDuration.inWholeSeconds + 59) / 60).toInt().coerceAtLeast(1),
        )
        is SleepTimerState.Enabled.WithEndOfChapter -> SleepTimerViewState.Running.WithEndOfChapter(
          chaptersRemaining = active.chaptersRemaining,
        )
      }
      _dialogState.value = BookPlayDialogViewState.SleepTimer(viewState = viewState)
    }
  }

  fun cancelSleepTimer() {
    sleepTimer.disable()
    dismissDialog()
  }

  fun extendSleepTimer(extraMinutes: Int) {
    sleepTimer.extend(extraMinutes.minutes)
    dismissDialog()
  }

  fun extendSleepTimerChapter() {
    val remaining = (sleepTimer.state.value as? SleepTimerState.Enabled.WithEndOfChapter)?.chaptersRemaining
      ?: return
    sleepTimer.enable(SleepTimerMode.EndOfChapter(remaining + 1))
    dismissDialog()
  }

  fun onBatteryOptimizationRequested() {
    navigator.goTo(Destination.BatteryOptimization)
  }

  fun toggleSkipSilence() {
    scope.launch {
      val book = bookRepository.get(bookId) ?: return@launch
      val skipSilence = book.content.skipSilence
      player.skipSilence(!skipSilence)
    }
  }

  private suspend fun currentBook(): Book? {
    return currentBookResolver.book(bookId)
  }

  @AssistedFactory
  interface Factory {
    fun create(bookId: BookId): BookPlayViewModel
  }
}

/** 12 hours — longer than any plausible sleep timer, and short enough to bound a stuck long-press. */
private const val MIN_SKIP_SECONDS = 3
private const val MAX_SKIP_SECONDS = 120

private const val MAX_SLEEP_TIME_MINUTES = 12 * 60

/** Hours before the sleep-tail question is worth asking; a 2 a.m. reopen is not a new day. */
private val SLEEP_RESUME_MIN_AGE_MS = 4.hours.inWholeMilliseconds

/** Older than this and the pending morning prompt is stale: clear it instead of asking. */
private val SLEEP_RESUME_MAX_AGE_MS = 24.hours.inWholeMilliseconds

private fun SleepTimerState.toViewState(): BookPlayViewState.SleepTimerViewState = when (this) {
  SleepTimerState.Disabled -> BookPlayViewState.SleepTimerViewState.Disabled
  is SleepTimerState.Enabled.WithDuration -> BookPlayViewState.SleepTimerViewState.Enabled.WithDuration(this.leftDuration)
  is SleepTimerState.Enabled.WithEndOfChapter -> BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter(this.chaptersRemaining)
}

/** Another device listened further; the book just jumped there and the listener can undo it. */
data class TakeOverNotice(
  val taken: PendingTakeOver,
  /** As the player counts them: chapter marks across all files. */
  val chapterNumber: Int,
  /** Inside that mark, as the player shows it. */
  val position: Long,
)
