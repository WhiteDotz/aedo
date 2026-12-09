package voice.features.sleepTimer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import voice.core.strings.R as StringsR

@Composable
fun SleepTimerDialog(
  viewState: SleepTimerViewState,
  onDismiss: () -> Unit,
  onIncrementSleepTime: () -> Unit,
  onDecrementSleepTime: () -> Unit,
  onAcceptSleepTime: (Int) -> Unit,
  onAcceptSleepAtEndOfChapter: () -> Unit,
  modifier: Modifier = Modifier,
  onIncrementChapterCount: () -> Unit = {},
  onDecrementChapterCount: () -> Unit = {},
  onCancelTimer: () -> Unit = {},
  onExtendByMinutes: (Int) -> Unit = {},
  onExtendByChapter: () -> Unit = {},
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
      when (val content = viewState.toSheetContent()) {
        is SleepTimerSheetContent.Off -> {
          CompactsRow {
            content.quickStartMinutes.forEach { time ->
              CompactButton(onClick = { onAcceptSleepTime(time) }) { Text(minutes(time)) }
            }
          }
          Spacer(modifier = Modifier.size(12.dp))
          CompactsRow {
            CompactButton(onClick = onAcceptSleepAtEndOfChapter) {
              Text(chapters(content.chapterCount))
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
            CompactButton(onClick = { onAcceptSleepTime(content.customSleepTime) }) {
              Text(minutes(content.customSleepTime))
            }
            IconButton(onClick = onIncrementSleepTime) {
              Icon(Icons.Outlined.Add, contentDescription = stringResource(StringsR.string.sleep_timer_button_increment))
            }
          }
        }
        is SleepTimerSheetContent.RunningTimed -> {
          Text(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = pluralStringResource(
              StringsR.plurals.sleep_timer_remaining,
              content.remainingMinutes,
              content.remainingMinutes,
            ),
            style = MaterialTheme.typography.bodySmall,
          )
          Spacer(modifier = Modifier.size(8.dp))
          CompactsRow {
            content.extendMinutes.forEach { extra ->
              CompactButton(onClick = { onExtendByMinutes(extra) }) {
                Text(stringResource(StringsR.string.sleep_timer_extend_short, extra))
              }
            }
            CompactButton(onClick = onCancelTimer, destructive = true) {
              Text(stringResource(StringsR.string.sleep_timer_cancel))
            }
          }
        }
        is SleepTimerSheetContent.RunningChapters -> {
          Text(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = chapters(content.chaptersRemaining),
            style = MaterialTheme.typography.bodySmall,
          )
          Spacer(modifier = Modifier.size(8.dp))
          CompactsRow {
            CompactButton(onClick = onExtendByChapter) {
              Text(stringResource(StringsR.string.sleep_timer_extend_chapter))
            }
            CompactButton(onClick = onCancelTimer, destructive = true) {
              Text(stringResource(StringsR.string.sleep_timer_cancel))
            }
          }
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
