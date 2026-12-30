package voice.features.playbackScreen.view

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import voice.core.ui.accessibleSlider
import voice.core.ui.formatTime
import kotlin.math.abs
import kotlin.time.Duration
import voice.core.strings.R as StringsR

@Composable
internal fun SliderRow(
  duration: Duration,
  playedTime: Duration,
  onSeek: (Duration) -> Unit,
  enabled: Boolean = true,
  /** Where the saved position sits inside this section: what was really listened. */
  listenedFraction: Float? = null,
  /** Where the last sleep timer stopped: what probably was not heard. */
  timerFraction: Float? = null,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    var localValue by remember { mutableFloatStateOf(0F) }
    var dragging by remember { mutableStateOf(false) }
    // The reported position lags a seek (it is persisted asynchronously), so after release we keep
    // showing the value the user chose until the report catches up — otherwise the thumb snaps back
    // to the stale pre-drag position for a beat and then leaps forward, which reads as jitter.
    var heldAfterSeek by remember { mutableStateOf<Float?>(null) }

    val liveFraction = (playedTime / duration).toFloat().coerceIn(0F, 1F)
    heldAfterSeek?.let { held ->
      // Release the hold as soon as the reported position lands near the chosen target. Done in an
      // effect, not the composition body — writing state that this pass already read is the classic
      // backwards write and forces a guaranteed extra recomposition frame.
      val caughtUp = abs(liveFraction - held) * duration.inWholeMilliseconds <= CATCH_UP_TOLERANCE_MS
      LaunchedEffect(caughtUp) {
        if (caughtUp) heldAfterSeek = null
      }
      // Hard deadline keyed on the hold itself (not the ticking position), so a seek that never
      // reflects back — book switched mid-hold, seek rejected — can't freeze the thumb.
      LaunchedEffect(held) {
        delay(HOLD_TIMEOUT_MS)
        heldAfterSeek = null
      }
    }

    val displayedFraction = when {
      dragging -> localValue
      else -> heldAfterSeek ?: liveFraction
    }
    // The label lives in the same Row as the slider, so its width sets the track's width. Pin it
    // to the widest string it can show (the full duration) via an invisible template — otherwise
    // every digit change mid-drag resizes the track and the thumb hops under a steady finger.
    Box(contentAlignment = Alignment.CenterEnd) {
      Text(
        text = formatTime(
          timeMs = duration.inWholeMilliseconds,
          durationMs = duration.inWholeMilliseconds,
        ),
        modifier = Modifier.alpha(0F),
      )
      Text(
        text = formatTime(
          timeMs = (duration * displayedFraction.toDouble()).inWholeMilliseconds,
          durationMs = duration.inWholeMilliseconds,
        ),
      )
    }
    val resources = LocalResources.current
    val progressLabel = stringResource(StringsR.string.playback_progress)
    val progressState = sliderRowStateDescription(
      resources = resources,
      positionMs = (duration * displayedFraction.toDouble()).inWholeMilliseconds,
      durationMs = duration.inWholeMilliseconds,
      listenedMs = listenedFraction?.let { (duration * it.toDouble()).inWholeMilliseconds },
      timerMs = timerFraction?.let { (duration * it.toDouble()).inWholeMilliseconds },
    )
    Box(Modifier.weight(1F)) {
      SliderMarks(listenedFraction, timerFraction)
      Slider(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 8.dp)
          .accessibleSlider(label = progressLabel, valueDescription = progressState),
        enabled = enabled,
        value = displayedFraction,
        onValueChange = {
          dragging = true
          localValue = it
        },
        onValueChangeFinished = {
          onSeek(duration * localValue.toDouble())
          heldAfterSeek = localValue
          dragging = false
        },
      )
    }
    Text(
      text = formatTime(
        timeMs = duration.inWholeMilliseconds,
        durationMs = duration.inWholeMilliseconds,
      ),
    )
  }
}

/**
 * Two thin marks above the track: a filled one for the saved position (what was listened) and a hollow one for
 * the end of a sleep timer (what played while the listener was probably asleep).
 */
@Composable
private fun SliderMarks(
  listenedFraction: Float?,
  timerFraction: Float?,
) {
  if (listenedFraction == null && timerFraction == null) return
  val primary = MaterialTheme.colorScheme.primary
  val outline = MaterialTheme.colorScheme.outline
  Canvas(
    Modifier
      .fillMaxWidth()
      .height(24.dp)
      .padding(horizontal = SliderTrackInset),
  ) {
    val stroke = 2.dp.toPx()
    val top = 2.dp.toPx()
    val length = 8.dp.toPx()
    timerFraction?.let { fraction ->
      drawLine(
        color = outline,
        start = Offset(size.width * fraction, top),
        end = Offset(size.width * fraction, top + length),
        strokeWidth = stroke,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
      )
    }
    listenedFraction?.let { fraction ->
      drawLine(
        color = primary,
        start = Offset(size.width * fraction, top),
        end = Offset(size.width * fraction, top + length),
        strokeWidth = stroke,
      )
    }
  }
}

// Material 3 insets the track by the thumb radius on each side.
private val SliderTrackInset = 10.dp

// How close (in playback time) the reported position must get to the seek target before the
// slider trusts it again. Position persists at 1s granularity; 2.5s absorbs one write cycle
// plus the auto-rewind-free seek landing slightly off the exact target.
private const val CATCH_UP_TOLERANCE_MS = 2_500L

private const val HOLD_TIMEOUT_MS = 2_000L

internal fun sliderRowStateDescription(
  resources: Resources,
  positionMs: Long,
  durationMs: Long,
  listenedMs: Long?,
  timerMs: Long?,
): String {
  val progress = resources.getString(
    StringsR.string.playback_progress_state,
    formatTime(positionMs, durationMs),
    formatTime(durationMs, durationMs),
  )
  val marks = buildList {
    listenedMs?.let { add(resources.getString(StringsR.string.playback_mark_listened, formatTime(it, durationMs))) }
    timerMs?.let { add(resources.getString(StringsR.string.playback_mark_timer, formatTime(it, durationMs))) }
  }
  if (marks.isEmpty()) return progress
  return resources.getString(
    StringsR.string.playback_progress_with_marks,
    progress,
    marks.reduce { acc, mark -> resources.getString(StringsR.string.playback_marks_summary, acc, mark) },
  )
}
