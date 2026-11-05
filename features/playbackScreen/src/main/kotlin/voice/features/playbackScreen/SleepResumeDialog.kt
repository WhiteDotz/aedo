package voice.features.playbackScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.ui.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import voice.core.strings.R as StringsR

/**
 * The morning after: the tail of the sleep timer played but was never counted, so the listener has
 * to say what really happened. Three answers, each one a different place in the book.
 */
@Composable
internal fun SleepResumeDialog(
  dialogState: BookPlayDialogViewState.SleepResume,
  viewModel: BookPlayViewModel,
) {
  val chapterLabel = dialogState.chapterName ?: stringResource(StringsR.string.sleep_resume_unknown_chapter)
  val timeOfDay = timeOfDay(dialogState.asleepAtEpochMillis)
  AlertDialog(
    onDismissRequest = viewModel::keepSleepProgress,
    title = {
      Text(text = stringResource(StringsR.string.sleep_resume_title))
    },
    text = {
      Column {
        Text(
          text = stringResource(
            StringsR.string.sleep_resume_message,
            formatTime(dialogState.floorPositionMs),
            chapterLabel,
          ),
        )
        Spacer(Modifier.size(4.dp))
        Text(
          text = timeOfDay,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = viewModel::keepSleepProgress) {
        Text(stringResource(StringsR.string.sleep_resume_keep))
      }
    },
    dismissButton = {
      Row {
        TextButton(onClick = { viewModel.goBackToSleepFloor(dialogState) }) {
          Text(stringResource(StringsR.string.sleep_resume_floor))
        }
        TextButton(onClick = { viewModel.restartAfterSleep(dialogState) }) {
          Text(stringResource(StringsR.string.sleep_resume_restart))
        }
      }
    },
  )
}

private fun timeOfDay(epochMillis: Long): String {
  val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
  return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(formatter)
}
