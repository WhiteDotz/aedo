package voice.core.playback.playstate

import androidx.datastore.core.DataStore
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import voice.core.data.repo.BookRepository
import voice.core.data.sleeptimer.SleepStop
import voice.core.data.store.SleepStopStore
import voice.core.featureflag.ExperimentalPlaybackPersistenceQualifier
import voice.core.featureflag.FeatureFlag
import voice.core.logging.api.Logger
import voice.core.playback.di.PlaybackScope
import voice.core.playback.history.PlaybackIntentHolder
import voice.core.playback.session.MediaId
import voice.core.playback.session.toMediaIdOrNull
import voice.core.sleeptimer.SleepProgressGate
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Inject
@SingleIn(PlaybackScope::class)
class PositionUpdater(
  private val bookRepo: BookRepository,
  private val scope: CoroutineScope,
  private val playStateManager: PlayStateManager,
  @ExperimentalPlaybackPersistenceQualifier
  private val experimentalPlaybackPersistenceFeatureFlag: FeatureFlag<Boolean>,
  private val sleepProgressGate: SleepProgressGate,
  @SleepStopStore private val sleepStopStore: DataStore<SleepStop?>,
  private val intentHolder: PlaybackIntentHolder,
) : Player.Listener {

  private var player: Player? = null
  private var updateJob: Job? = null

  /** Wall clock of the last tail write; in-memory on purpose, a restart mid-night only costs one write. */
  @Volatile
  private var lastSleepTailWriteMs: Long = 0L

  fun attachTo(player: Player) {
    this.player?.removeListener(this)
    this.player = player
    player.addListener(this)

    updateJob = scope.launch {
      combine(
        playStateManager.flow,
        experimentalPlaybackPersistenceFeatureFlag.flow,
      ) { playState, featureFlag ->
        (playState == PlayStateManager.PlayState.Playing) to featureFlag.value
      }
        .distinctUntilChanged()
        .collectLatest { (playing, experimentalPersistence) ->
          if (playing) {
            while (true) {
              delay(
                if (experimentalPersistence) {
                  5.minutes
                } else {
                  1.seconds
                },
              )
              flushPositionNow()
            }
          }
        }
    }
  }

  override fun onPositionDiscontinuity(
    oldPosition: Player.PositionInfo,
    newPosition: Player.PositionInfo,
    reason: Int,
  ) {
    // The sleep-timer pause / auto-rewind seeks back internally right after stopping. That rewind
    // is bookkeeping, not where listening ended: recording it would overwrite the tail's real end
    // position in SleepStop. ListeningEventRecorder clears the flag for the next real seek, so this
    // listener must stay attached before it (PlaybackModule attach order).
    if (intentHolder.suppressNextSeek) return
    val oldSnapshot = oldPosition.positionSnapshot()
    val newSnapshot = newPosition.positionSnapshot() ?: player?.positionSnapshot()
    val snapshots = if (oldSnapshot?.mediaId?.bookId != newSnapshot?.mediaId?.bookId) {
      listOfNotNull(oldSnapshot, newSnapshot)
    } else {
      listOfNotNull(newSnapshot ?: oldSnapshot)
    }
    flushPositions(snapshots)
  }

  override fun onPlayWhenReadyChanged(
    playWhenReady: Boolean,
    reason: Int,
  ) {
    flushPosition()
  }

  override fun onPlaybackStateChanged(playbackState: Int) {
    if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
      flushPosition()
    }
  }

  override fun onMediaItemTransition(
    mediaItem: MediaItem?,
    reason: Int,
  ) {
    flushPosition()
  }

  private fun flushPosition() {
    val snapshot = player?.positionSnapshot() ?: return
    flushPositions(listOf(snapshot))
  }

  private fun flushPositions(snapshots: List<PositionSnapshot>) {
    if (snapshots.isEmpty()) return
    scope.launch {
      snapshots.forEach { persistPosition(it) }
    }
  }

  suspend fun flushPositionNow() {
    val snapshot = player?.positionSnapshot() ?: return
    persistPosition(snapshot)
  }

  private suspend fun persistPosition(snapshot: PositionSnapshot) {
    val gate = sleepProgressGate.state.value
    if (!gate.counting) {
      recordSleepTail(gate.runId, snapshot)
      return
    }
    bookRepo.updateBook(snapshot.mediaId.bookId) { content ->
      if (snapshot.mediaId.chapterId in content.chapters) {
        Logger.d("${snapshot.positionMs} is the new position!")
        content.copy(
          currentChapter = snapshot.mediaId.chapterId,
          positionInChapter = snapshot.positionMs,
          lastPlayedAt = Instant.now(),
        )
      } else {
        Logger.w("${snapshot.mediaId} not in $content")
        content
      }
    }
  }

  /**
   * The sleep tail plays but must not move the saved position: the listener is probably asleep, and
   * "where I am" would jump to the end of a timer nobody heard. The book keeps the last honest
   * position and the tail writes its own marker, which the playback screen turns into a question
   * the next day.
   */
  private suspend fun recordSleepTail(
    runId: Long,
    snapshot: PositionSnapshot,
  ) {
    val now = System.currentTimeMillis()
    val newRun = sleepStopStore.data.first()?.runId != runId
    if (!newRun && now - lastSleepTailWriteMs < SLEEP_TAIL_WRITE_INTERVAL_MS) return
    sleepStopStore.updateData { current ->
      when {
        // First report of this run: the floor is the position counted a moment ago, which is where
        // the previous save left the book.
        current?.runId != runId -> SleepStop(
          runId = runId,
          bookId = snapshot.mediaId.bookId.value,
          chapterId = snapshot.mediaId.chapterId.value,
          floorPositionMs = snapshot.positionMs,
          stoppedPositionMs = snapshot.positionMs,
          stoppedChapterId = snapshot.mediaId.chapterId.value,
          atEpochMillis = now,
        )
        // Same run: only the far end of the tail moves, and only every few seconds (a DataStore
        // write per second for ten minutes buys nothing).
        else -> current.copy(
          stoppedPositionMs = snapshot.positionMs,
          stoppedChapterId = snapshot.mediaId.chapterId.value,
        )
      }
    }
    lastSleepTailWriteMs = now
  }

  fun release() {
    player?.removeListener(this)
    updateJob?.cancel()
  }
}

private const val SLEEP_TAIL_WRITE_INTERVAL_MS = 15_000L

private data class PositionSnapshot(
  val mediaId: MediaId.Chapter,
  val positionMs: Long,
)

private fun Player.positionSnapshot(): PositionSnapshot? {
  val mediaItem = currentMediaItem ?: return null
  val position = currentPosition.takeIf { it >= 0 } ?: return null
  val mediaId = mediaItem.mediaId.toMediaIdOrNull() as? MediaId.Chapter ?: return null
  return PositionSnapshot(mediaId, position)
}

private fun Player.PositionInfo.positionSnapshot(): PositionSnapshot? {
  val mediaItem = mediaItem ?: return null
  val position = positionMs.takeIf { it >= 0 } ?: return null
  val mediaId = mediaItem.mediaId.toMediaIdOrNull() as? MediaId.Chapter ?: return null
  return PositionSnapshot(mediaId, position)
}
