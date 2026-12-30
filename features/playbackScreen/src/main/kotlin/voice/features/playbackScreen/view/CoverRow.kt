package voice.features.playbackScreen.view

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import voice.core.data.BookId
import voice.core.strings.R
import voice.core.ui.ImmutableFile
import voice.core.ui.formatTime
import voice.features.playbackScreen.BookPlayViewState

@Composable
internal fun CoverRow(
  bookId: BookId,
  sharedTransitionScope: SharedTransitionScope?,
  cover: ImmutableFile?,
  sleepTimerState: BookPlayViewState.SleepTimerViewState,
  onPlayClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BoxWithConstraints(
    modifier = modifier,
    contentAlignment = Alignment.Center,
  ) {
    val frameWidth = coverFrameWidth(maxWidth = maxWidth, maxHeight = maxHeight)
    val frameHeight = frameWidth / COVER_ASPECT_RATIO
    Box(modifier = Modifier.size(width = frameWidth, height = frameHeight)) {
      Cover(
        bookId = bookId,
        sharedTransitionScope = sharedTransitionScope,
        onClick = onPlayClick,
        cover = cover,
        modifier = Modifier.fillMaxSize(),
      )
      when (sleepTimerState) {
        BookPlayViewState.SleepTimerViewState.Disabled -> {
        }
        is BookPlayViewState.SleepTimerViewState.Enabled -> {
          val label = when (sleepTimerState) {
            is BookPlayViewState.SleepTimerViewState.Enabled.WithDuration -> formatTime(
              timeMs = sleepTimerState.leftDuration.inWholeMilliseconds,
            )
            is BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter -> pluralStringResource(
              R.plurals.end_of_chapter_count,
              sleepTimerState.chaptersRemaining,
              sleepTimerState.chaptersRemaining,
            )
          }
          val status = sleepTimerStateDescription(LocalResources.current, sleepTimerState)
          val accessibleLabel = stringResource(R.string.sleep_timer_badge, status)
          Text(
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(top = 8.dp, end = 8.dp)
              // a badge, not a button: it reports the timer, the app bar owns the action
              .background(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(percent = 50),
              )
              .padding(horizontal = 10.dp, vertical = 4.dp)
              .clearAndSetSemantics {
                contentDescription = accessibleLabel
                stateDescription = status
              },
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
          )
        }
      }
    }
  }
}
