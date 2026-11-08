package voice.features.playbackScreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import voice.core.ui.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import voice.core.strings.R as StringsR

/**
 * The morning after: the tail of the sleep timer played but was never counted, so the listener has to say what
 * really happened. Three answers, each one a different place in the book, stacked and the same width — the old
 * confirm/dismiss pair put a long action next to a short one and read as one row of scattered words.
 */
@Composable
internal fun SleepResumeDialog(
  dialogState: BookPlayDialogViewState.SleepResume,
  viewModel: BookPlayViewModel,
) {
  val chapterLabel = dialogState.chapterName ?: stringResource(StringsR.string.sleep_resume_unknown_chapter)
  val timeOfDay = timeOfDay(dialogState.asleepAtEpochMillis)
  Dialog(onDismissRequest = viewModel::keepSleepProgress) {
    Surface(
      shape = MaterialTheme.shapes.extraLarge,
      tonalElevation = 6.dp,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Column(Modifier.padding(24.dp)) {
        Text(
          text = stringResource(StringsR.string.sleep_resume_title),
          style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(12.dp))
        Text(
          text = stringResource(
            StringsR.string.sleep_resume_message,
            formatTime(dialogState.floorPositionMs),
            chapterLabel,
          ),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = timeOfDay,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(20.dp))

        Button(
          onClick = viewModel::keepSleepProgress,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(StringsR.string.sleep_resume_keep), Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
          onClick = { viewModel.restartAfterSleep(dialogState) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(StringsR.string.sleep_resume_restart), Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
          onClick = { viewModel.goBackToSleepFloor(dialogState) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(StringsR.string.sleep_resume_floor), Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(4.dp))
        TextButton(
          onClick = viewModel::keepSleepProgress,
          modifier = Modifier.align(Alignment.End),
        ) {
          Text(stringResource(StringsR.string.close))
        }
      }
    }
  }
}

private fun timeOfDay(epochMillis: Long): String {
  val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
  return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(formatter)
}
