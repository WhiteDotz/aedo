package voice.features.playbackScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt
import voice.core.strings.R as StringsR

/** How far the skip buttons jump, set by holding either of them. */
@Composable
internal fun SkipAmountDialog(
  seconds: Int,
  onConfirm: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var value by remember { mutableFloatStateOf(seconds.toFloat()) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(StringsR.string.pref_seek_time)) },
    text = {
      Column {
        Text(pluralStringResource(StringsR.plurals.seconds, value.roundToInt(), value.roundToInt()))
        Slider(
          value = value,
          onValueChange = { value = it },
          valueRange = 3f..120f,
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm(value.roundToInt())
          onDismiss()
        },
      ) {
        Text(stringResource(StringsR.string.dialog_confirm))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(StringsR.string.dialog_cancel)) }
    },
  )
}
