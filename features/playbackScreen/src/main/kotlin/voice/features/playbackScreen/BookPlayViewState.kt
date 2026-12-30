package voice.features.playbackScreen

import androidx.compose.runtime.Immutable
import voice.core.data.ChapterId
import voice.core.data.PlaybackToolbarAction
import voice.core.playback.misc.Decibel
import voice.core.ui.ImmutableFile
import voice.features.sleepTimer.SleepTimerViewState
import kotlin.time.Duration

@Immutable
data class BookPlayViewState(
  val chapterName: String?,
  val showPreviousNextButtons: Boolean,
  val title: String,
  val sleepTimerState: SleepTimerViewState,
  val playedTime: Duration,
  val duration: Duration,
  val playing: Boolean,
  val cover: ImmutableFile?,
  val skipSilence: Boolean,
  val characterCount: Int,
  val editChapterNamesVisible: Boolean,
  val toolbarActions: Set<PlaybackToolbarAction>,
  /** Where the saved position sits inside the current section; null when it belongs to another one. */
  val listenedFraction: Float? = null,
  /** Where the last sleep timer stopped inside the current section; null until a night with a timer. */
  val timerFraction: Float? = null,
  /** How far the skip buttons jump; shown on them so the gesture stops being a guess. */
  val seekSeconds: Int = 20,
  /** Whether the user enabled the character list button in settings. */
  val showCharacterList: Boolean = false,
) {

  sealed interface SleepTimerViewState {
    data object Disabled : SleepTimerViewState

    sealed interface Enabled : SleepTimerViewState {
      @JvmInline
      value class WithEndOfChapter(val chaptersRemaining: Int) : Enabled

      @JvmInline
      value class WithDuration(val leftDuration: Duration) : Enabled
    }
  }

  init {
    require(duration > Duration.ZERO) {
      "Duration must be positive in $this"
    }
  }
}

internal sealed interface BookPlayDialogViewState {
  data class SpeedDialog(val speed: Float) : BookPlayDialogViewState {

    val maxSpeed: Float get() = if (speed < 2F) 2F else 3.5F
  }

  data class VolumeGainDialog(
    val gain: Decibel,
    val valueFormatted: String,
    val maxGain: Decibel,
    val remember: Boolean,
  ) : BookPlayDialogViewState

  data class SelectChapterDialog(val items: List<ItemViewState>) : BookPlayDialogViewState {

    data class ItemViewState(
      val number: Int,
      val name: String,
      val active: Boolean,
      val time: String,
    )
  }

  @JvmInline
  value class SleepTimer(val viewState: SleepTimerViewState) : BookPlayDialogViewState

  /**
   * Asked once the morning after a sleep timer ran into its tail. The saved position is the floor
   * (the last place that counted); the audio itself stopped somewhere deeper.
   */
  data object SkipAmount : BookPlayDialogViewState

  data class SleepResume(
    val chapterId: ChapterId,
    val floorPositionMs: Long,
    val chapterName: String?,
    /** When the tail began — roughly when the listener fell asleep. */
    val asleepAtEpochMillis: Long,
    /** Deduplicated starts armed during that night's chain, in chronological order. */
    val starts: List<StartOption> = emptyList(),
    /** Where the audio actually stopped deep in the tail; null until a tail reported a position. */
    val stoppedPositionMs: Long? = null,
    val stoppedChapterId: ChapterId? = null,
    val stoppedChapterName: String? = null,
  ) : BookPlayDialogViewState {

    data class StartOption(
      val chapterId: ChapterId,
      val chapterName: String?,
      val positionMs: Long,
      val armedMinutes: Int,
      val atEpochMillis: Long,
    )
  }

  data object ToolbarActions : BookPlayDialogViewState
}
