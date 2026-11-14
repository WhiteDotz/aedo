package voice.core.playback.playstate

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger
import java.util.Locale

@Inject
class PlayStateDelegatingListener(private val playStateManager: PlayStateManager) : Player.Listener {
  private lateinit var player: Player
  private var lastLoggedPlayState: PlayStateManager.PlayState? = null

  fun attachTo(player: Player) {
    this.player = player
    player.addListener(this)
    updatePlayState()
  }

  override fun onPlaybackStateChanged(playbackState: Int) {
    updatePlayState()
  }

  override fun onPlayWhenReadyChanged(
    playWhenReady: Boolean,
    reason: Int,
  ) {
    updatePlayState()
  }

  override fun onMediaItemTransition(
    mediaItem: MediaItem?,
    reason: Int,
  ) {
    // A book or chapter change is context worth recording even when the play state doesn't move.
    updatePlayState(forceLog = true)
  }

  private fun updatePlayState(forceLog: Boolean = false) {
    val playbackState = player.playbackState
    val playState = when {
      playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE -> PlayStateManager.PlayState.Paused
      player.playWhenReady -> PlayStateManager.PlayState.Playing
      else -> PlayStateManager.PlayState.Paused
    }
    playStateManager.playState = playState
    if (forceLog || playState != lastLoggedPlayState) {
      lastLoggedPlayState = playState
      logTransition(playState)
    }
  }

  /** Playback context for the diagnostic log: state, what is playing and where it stands. */
  private fun logTransition(playState: PlayStateManager.PlayState) {
    val metadata = player.currentMediaItem?.mediaMetadata
    val title = metadata?.title?.toString()?.ifBlank { null }
    val what = buildList {
      add(title ?: "elemento desconocido")
      metadata?.artist?.toString()?.let { add(it) }
    }.joinToString(" — ")
    val stateLabel = when (playState) {
      PlayStateManager.PlayState.Playing -> "Reproducción en curso"
      PlayStateManager.PlayState.Paused -> "Reproducción pausada"
    }
    Logger.i("$stateLabel: $what · posición ${formatPosition(player.currentPosition)} de ${formatPosition(player.duration)}")
  }

  private fun formatPosition(milliseconds: Long): String {
    if (milliseconds < 0) return "?"
    val totalSeconds = milliseconds / 1000
    return String.format(Locale.US, "%d:%02d:%02d", totalSeconds / 3600, totalSeconds % 3600 / 60, totalSeconds % 60)
  }
}
