package voice.features.playbackScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
 * The morning after: the tail of the sleep timer played but was never counted, so the listener
 * chooses where to continue. "Keep all progress" and "Start book over" stay as first-class actions,
 * and every distinct timer start from that night's chain is listed so the listener can pick one.
 */
@Composable
internal fun SleepResumeDialog(
  dialogState: BookPlayDialogViewState.SleepResume,
  viewModel: BookPlayViewModel,
) {
  var confirmRestart by remember { mutableStateOf(false) }
  val chapterLabel = dialogState.chapterName ?: stringResource(StringsR.string.sleep_resume_unknown_chapter)
  val stoppedChapterLabel = dialogState.stoppedChapterName ?: chapterLabel
  val stoppedPositionMs = dialogState.stoppedPositionMs ?: dialogState.floorPositionMs
  val timeOfDay = timeOfDay(dialogState.asleepAtEpochMillis)
  Dialog(onDismissRequest = viewModel::dismissSleepResume) {
    Surface(
      shape = MaterialTheme.shapes.extraLarge,
      tonalElevation = 6.dp,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Column(
        modifier = Modifier
          .verticalScroll(rememberScrollState())
          .padding(24.dp),
      ) {
        Text(
          text = stringResource(StringsR.string.sleep_resume_title),
          style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(12.dp))
        Text(
          text = stringResource(
            StringsR.string.sleep_resume_message,
            formatTime(stoppedPositionMs),
            stoppedChapterLabel,
            formatTime(dialogState.floorPositionMs),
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
        if (dialogState.starts.isNotEmpty()) {
          Spacer(Modifier.height(12.dp))
          Text(
            text = stringResource(StringsR.string.sleep_resume_starts_heading),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(8.dp))
          dialogState.starts.forEach { start ->
            val startChapterLabel = start.chapterName ?: chapterLabel
            val label = if (start.armedMinutes > 0) {
              stringResource(
                StringsR.string.sleep_resume_start_item,
                timeOfDay(start.atEpochMillis),
                startChapterLabel,
                formatTime(start.positionMs),
                start.armedMinutes,
              )
            } else {
              stringResource(
                StringsR.string.sleep_resume_start_item_no_duration,
                timeOfDay(start.atEpochMillis),
                startChapterLabel,
                formatTime(start.positionMs),
              )
            }
            OutlinedButton(
              onClick = { viewModel.restoreSleepStart(start) },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(label, Modifier.padding(vertical = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
          }
        } else {
          Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(
          onClick = { viewModel.goBackToSleepFloor(dialogState) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(StringsR.string.sleep_resume_floor), Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
          onClick = { confirmRestart = true },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(StringsR.string.sleep_resume_book_start), Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(4.dp))
        TextButton(
          onClick = viewModel::dismissSleepResume,
          modifier = Modifier.align(Alignment.End),
        ) {
          Text(stringResource(StringsR.string.close))
        }
      }
    }
  }
  if (confirmRestart) {
    AlertDialog(
      onDismissRequest = { confirmRestart = false },
      title = { Text(stringResource(StringsR.string.sleep_resume_restart_confirm_title)) },
      text = { Text(stringResource(StringsR.string.sleep_resume_restart_confirm_message)) },
      confirmButton = {
        TextButton(
          onClick = {
            confirmRestart = false
            viewModel.restartBookAfterSleep()
          },
        ) {
          Text(stringResource(StringsR.string.sleep_resume_book_start))
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmRestart = false }) {
          Text(stringResource(StringsR.string.dialog_cancel))
        }
      },
    )
  }
}

private fun timeOfDay(epochMillis: Long): String {
  val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
  return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(formatter)
}
