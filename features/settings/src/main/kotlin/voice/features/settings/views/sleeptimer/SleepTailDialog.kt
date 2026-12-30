package voice.features.settings.views.sleeptimer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepZoneMode
import voice.core.ui.accessibleSlider
import kotlin.math.roundToInt
import voice.core.strings.R as StringsR

/**
 * How much of a sleep timer is allowed to move the saved position. The tail plays but is not
 * counted, because by then the listener is usually asleep.
 */
@Composable
internal fun SleepTailDialog(
  mode: SleepZoneMode,
  countedPercent: Int,
  uncountedMinutes: Int,
  onConfirm: (mode: SleepZoneMode, countedPercent: Int, uncountedMinutes: Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var selected by remember { mutableStateOf(mode) }
  var percent by remember { mutableFloatStateOf(countedPercent.toFloat()) }
  var minutes by remember { mutableFloatStateOf(uncountedMinutes.toFloat()) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(StringsR.string.pref_sleep_tail)) },
    text = {
      Column {
        Text(
          text = stringResource(StringsR.string.pref_sleep_tail_info),
          style = MaterialTheme.typography.bodyMedium,
        )
        Column(Modifier.selectableGroup().padding(top = 12.dp)) {
          ModeRow(
            label = stringResource(StringsR.string.pref_sleep_tail_mode_percent),
            selected = selected == SleepZoneMode.PERCENT,
            onSelect = { selected = SleepZoneMode.PERCENT },
          )
          ModeRow(
            label = stringResource(StringsR.string.pref_sleep_tail_mode_time),
            selected = selected == SleepZoneMode.TIME,
            onSelect = { selected = SleepZoneMode.TIME },
          )
        }
        when (selected) {
          SleepZoneMode.PERCENT -> {
            val counted = percent.roundToInt()
            val percentText = stringResource(StringsR.string.pref_sleep_tail_percent, counted, 100 - counted)
            Text(percentText)
            Slider(
              modifier = Modifier.accessibleSlider(
                label = stringResource(StringsR.string.pref_sleep_tail_mode_percent),
                valueDescription = percentText,
              ),
              value = percent,
              onValueChange = { percent = it },
              valueRange = SleepTimerPreference.MIN_COUNTED_PERCENT.toFloat()..SleepTimerPreference.MAX_COUNTED_PERCENT.toFloat(),
              steps = 9,
            )
          }
          SleepZoneMode.TIME -> {
            val minutesValue = minutes.roundToInt()
            val minutesText = pluralStringResource(StringsR.plurals.pref_sleep_tail_minutes, minutesValue, minutesValue)
            Text(minutesText)
            Slider(
              modifier = Modifier.accessibleSlider(
                label = stringResource(StringsR.string.pref_sleep_tail_mode_time),
                valueDescription = minutesText,
              ),
              value = minutes,
              onValueChange = { minutes = it },
              valueRange = SleepTimerPreference.MIN_UNCOUNTED_MINUTES.toFloat()..SleepTimerPreference.MAX_UNCOUNTED_MINUTES.toFloat(),
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm(selected, percent.roundToInt(), minutes.roundToInt())
          onDismiss()
        },
      ) {
        Text(stringResource(StringsR.string.dialog_confirm))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(StringsR.string.dialog_cancel))
      }
    },
  )
}

@Composable
private fun ModeRow(
  label: String,
  selected: Boolean,
  onSelect: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
      .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(selected = selected, onClick = null)
    Text(label, Modifier.padding(start = 12.dp))
  }
}
