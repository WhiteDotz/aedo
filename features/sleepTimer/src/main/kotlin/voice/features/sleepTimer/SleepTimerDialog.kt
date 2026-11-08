package voice.features.sleepTimer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import voice.core.strings.R as StringsR

@Composable
fun SleepTimerDialog(
  viewState: SleepTimerViewState,
  onDismiss: () -> Unit,
  onIncrementSleepTime: () -> Unit,
  onDecrementSleepTime: () -> Unit,
  onAcceptSleepTime: (Int) -> Unit,
  onAcceptSleepAtEndOfChapter: () -> Unit,
  onIncrementChapterCount: () -> Unit = {},
  onDecrementChapterCount: () -> Unit = {},
  onCancelTimer: () -> Unit = {},
  onExtendTimer: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  ModalBottomSheet(
    modifier = modifier,
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column {
      Text(
        modifier = Modifier
          .padding(horizontal = 16.dp)
          .fillMaxWidth(),
        text = stringResource(id = StringsR.string.sleep_timer_title),
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.size(16.dp))
      CompactsRow {
        listOf(5, 10, 15).forEach { time ->
          CompactButton(onClick = { onAcceptSleepTime(time) }) { Text(minutes(time)) }
        }
      }
      viewState.activeMinutes?.let { left ->
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          modifier = Modifier.padding(horizontal = 16.dp),
          text = pluralStringResource(StringsR.plurals.sleep_timer_remaining, left, left),
          style = MaterialTheme.typography.bodySmall,
        )
        CompactsRow {
          CompactButton(onClick = onExtendTimer) { Text(plus(viewState.customSleepTime)) }
          CompactButton(onClick = { onAcceptSleepTime((left + 5)) }) { Text(plus(5)) }
          CompactButton(onClick = { onAcceptSleepTime((left + 15)) }) { Text(plus(15)) }
          CompactButton(onClick = onCancelTimer, destructive = true) { Text(stringResource(StringsR.string.sleep_timer_cancel)) }
        }
      }
      Spacer(modifier = Modifier.size(12.dp))
      CompactsRow {
        CompactButton(onClick = onAcceptSleepAtEndOfChapter) {
          Text(chapters(viewState.chapterCount))
        }
        IconButton(onClick = onDecrementChapterCount) {
          Icon(Icons.Outlined.Remove, contentDescription = stringResource(StringsR.string.sleep_timer_button_decrement))
        }
        IconButton(onClick = onIncrementChapterCount) {
          Icon(Icons.Outlined.Add, contentDescription = stringResource(StringsR.string.sleep_timer_button_increment))
        }
      }
      Spacer(modifier = Modifier.size(8.dp))
      CompactsRow {
        IconButton(onClick = onDecrementSleepTime) {
          Icon(Icons.Outlined.Remove, contentDescription = stringResource(StringsR.string.sleep_timer_button_decrement))
        }
        CompactButton(onClick = { onAcceptSleepTime(viewState.customSleepTime) }) {
          Text(minutes(viewState.customSleepTime))
        }
        IconButton(onClick = onIncrementSleepTime) {
          Icon(Icons.Outlined.Add, contentDescription = stringResource(StringsR.string.sleep_timer_button_increment))
        }
      }
      Spacer(modifier = Modifier.size(32.dp))
    }
  }
}

/** The sheet is a handful of taps on small buttons, not a menu of full-width rows. */
@Composable
private fun CompactsRow(content: @Composable RowScope.() -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    content = content,
  )
}

@Composable
private fun CompactButton(
  onClick: () -> Unit,
  destructive: Boolean = false,
  content: @Composable () -> Unit,
) {
  OutlinedButton(
    onClick = onClick,
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    colors = if (destructive) {
      ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
    } else {
      ButtonDefaults.outlinedButtonColors()
    },
  ) {
    content()
  }
}

private fun plus(minutes: Int): String = "+$minutes min"

@Composable
private fun ContinuousPressIcon(
  onEmit: () -> Unit,
  icon: ImageVector,
  contentDescription: String,
  modifier: Modifier = Modifier,
) {
  var isPressed by remember { mutableStateOf(false) }

  LaunchedEffect(isPressed, onEmit) {
    if (isPressed) {
      delay(500)
      while (isPressed) {
        onEmit()
        delay(100)
      }
    }
  }
  val interactionSource = remember { MutableInteractionSource() }
  Icon(
    imageVector = icon,
    contentDescription = contentDescription,
    modifier = modifier
      .size(48.dp)
      .combinedClickable(
        interactionSource = interactionSource,
        indication = ripple(),
        onClick = onEmit,
        onLongClick = { isPressed = true },
      )
      .padding(12.dp),
  )
  LaunchedEffect(interactionSource) {
    interactionSource.interactions.collect { interaction ->
      if (interaction is PressInteraction.Release ||
        interaction is PressInteraction.Cancel
      ) {
        isPressed = false
      }
    }
  }
}

@Composable
@ReadOnlyComposable
private fun minutes(minutes: Int): String {
  return pluralStringResource(StringsR.plurals.minutes, minutes, minutes)
}

@Composable
@ReadOnlyComposable
private fun chapters(count: Int): String {
  return pluralStringResource(StringsR.plurals.end_of_chapter_count, count, count)
}
