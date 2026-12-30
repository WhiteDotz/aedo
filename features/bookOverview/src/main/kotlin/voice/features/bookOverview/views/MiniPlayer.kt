package voice.features.bookOverview.views

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import voice.core.ui.ImmutableFile
import voice.core.ui.formatTime
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import voice.core.strings.R as StringsR
import voice.core.ui.R as UiR

/**
 * A 4 dp track with a small thumb. Material's Slider is a control for a dialog, not a strip under a list: at this
 * height it drew a bar as tall as the cover row.
 */
@Composable
private fun MiniSeekBar(
  fraction: Float,
  onSeek: (Float) -> Unit,
  title: String,
  durationMs: Long,
  modifier: Modifier = Modifier,
) {
  var dragging by remember { mutableStateOf(false) }
  var dragged by remember { mutableFloatStateOf(0f) }
  val shown = if (dragging) dragged else fraction.coerceIn(0f, 1f)
  val resources = LocalResources.current
  val seekDescription = stringResource(StringsR.string.mini_player_seek, title)
  val seekState = miniSeekStateDescription(resources, shown, durationMs)
  val active = MaterialTheme.colorScheme.primary
  val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
  Box(
    modifier
      .fillMaxWidth()
      // Visual track stays 4 dp, but the touch and accessibility target must be at least 48 dp.
      .height(48.dp)
      .semantics {
        contentDescription = seekDescription
        stateDescription = seekState
        progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
        setProgress { target ->
          onSeek(target.coerceIn(0f, 1f))
          true
        }
      }
      .pointerInput(Unit) {
        detectTapGestures { offset -> onSeek((offset.x / size.width).coerceIn(0f, 1f)) }
      }
      .pointerInput(Unit) {
        detectHorizontalDragGestures(
          onDragStart = { offset ->
            dragging = true
            dragged = (offset.x / size.width).coerceIn(0f, 1f)
          },
          onDragEnd = {
            // one seek per gesture:every step of the drag would be a command to the player
            onSeek(dragged)
            dragging = false
          },
          onDragCancel = { dragging = false },
        ) { change, _ ->
          dragged = (change.position.x / size.width).coerceIn(0f, 1f)
        }
      },
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val centerY = size.height / 2
      val stroke = 4.dp.toPx()
      drawLine(inactive, Offset(0f, centerY), Offset(size.width, centerY), stroke, StrokeCap.Round)
      drawLine(active, Offset(0f, centerY), Offset(size.width * shown, centerY), stroke, StrokeCap.Round)
      drawCircle(active, radius = 6.dp.toPx(), center = Offset(size.width * shown, centerY))
    }
  }
}

/**
 * What is playing, always one tap away from the shelves. The bar answers the two questions the library screen
 * otherwise cannot: which book is sounding right now, and how far into it.
 */
@Composable
internal fun MiniPlayer(
  title: String,
  cover: ImmutableFile?,
  playing: Boolean,
  fraction: Float,
  onOpen: () -> Unit,
  onPlayPause: () -> Unit,
  onSeek: (Float) -> Unit,
  durationMs: Long = 0L,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation = 3.dp,
  ) {
    Column(Modifier.navigationBarsPadding()) {
      MiniSeekBar(
        fraction = fraction,
        onSeek = onSeek,
        title = title,
        durationMs = durationMs,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp),
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onOpen)
          .padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        AsyncImage(
          model = cover?.file,
          placeholder = painterResource(id = UiR.drawable.album_art),
          error = painterResource(id = UiR.drawable.album_art),
          contentScale = ContentScale.Crop,
          contentDescription = null,
          modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp)),
        )
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier
            .weight(1f)
            .padding(horizontal = 12.dp),
        )
        IconButton(onClick = onPlayPause) {
          Icon(
            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (playing) StringsR.string.pause else StringsR.string.play),
          )
        }
      }
    }
  }
}

internal fun miniSeekStateDescription(
  resources: Resources,
  fraction: Float,
  durationMs: Long,
): String {
  val clamped = fraction.coerceIn(0f, 1f)
  return if (durationMs > 0L) {
    val positionMs = (durationMs * clamped).roundToLong()
    resources.getString(
      StringsR.string.mini_player_seek_state,
      formatTime(positionMs, durationMs),
      formatTime(durationMs, durationMs),
    )
  } else {
    resources.getString(StringsR.string.mini_player_seek_percent, (clamped * 100f).roundToInt())
  }
}
