package voice.features.playbackScreen

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import voice.core.ui.accessibleSlider
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import voice.core.strings.R as StringsR

@Composable
internal fun SpeedDialog(
  dialogState: BookPlayDialogViewState.SpeedDialog,
  viewModel: BookPlayViewModel,
) {
  val locale = LocalResources.current.configuration.locales.get(0) ?: Locale.getDefault()
  val speedValue = stringResource(
    StringsR.string.playback_speed_value,
    formatSpeedValue(dialogState.speed, locale),
  )
  val speedLabel = stringResource(StringsR.string.playback_speed)
  AlertDialog(
    onDismissRequest = { viewModel.dismissDialog() },
    confirmButton = {
      TextButton(onClick = { viewModel.dismissDialog() }) {
        Text(stringResource(id = StringsR.string.close))
      }
    },
    title = {
      Text(speedLabel)
    },
    text = {
      Column {
        Text("$speedLabel: $speedValue")
        val valueRange = 0.5F..dialogState.maxSpeed
        val rangeSize = valueRange.endInclusive - valueRange.start
        val stepSize = 0.05
        val steps = (rangeSize / stepSize).toInt() - 1
        Slider(
          modifier = Modifier.accessibleSlider(label = speedLabel, valueDescription = speedValue),
          steps = steps,
          valueRange = valueRange,
          value = dialogState.speed,
          onValueChange = {
            viewModel.onPlaybackSpeedChanged(it)
          },
        )
      }
    },
  )
}

internal fun formatSpeedValue(
  speed: Float,
  locale: Locale = Locale.getDefault(),
): String {
  return DecimalFormat("0.00", DecimalFormatSymbols.getInstance(locale)).format(speed)
}
