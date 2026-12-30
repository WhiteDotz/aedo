package voice.features.settings.views.sleeptimer

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.ui.accessibleSlider
import kotlin.math.roundToInt
import voice.core.strings.R as StringsR

/**
 * How loud a knock must be, with a live meter to calibrate it: the bar is the current microphone
 * level, the mark is where the threshold sits — a knock counts when the bar reaches the mark. Both
 * come from the same [SleepTimerPreference.knockThresholdRms] the detector uses at night.
 */
@Composable
internal fun KnockThresholdRow(
  thresholdLevel: Int,
  meter: () -> Flow<Double>,
  onThresholdChange: (Int) -> Unit,
) {
  val context = LocalContext.current
  var metering by rememberSaveable { mutableStateOf(false) }
  val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) metering = true
  }
  val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
    PackageManager.PERMISSION_GRANTED

  Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = stringResource(StringsR.string.pref_sleep_knock_threshold),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.weight(1f),
      )
      IconButton(
        onClick = {
          when {
            metering -> metering = false
            hasPermission -> metering = true
            else -> requestPermission.launch(Manifest.permission.RECORD_AUDIO)
          }
        },
      ) {
        Icon(
          imageVector = if (metering && hasPermission) Icons.Outlined.MicOff else Icons.Outlined.Mic,
          contentDescription = stringResource(
            if (metering) StringsR.string.pref_sleep_knock_meter_stop else StringsR.string.pref_sleep_knock_meter_start,
          ),
          tint = if (metering) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    val thresholdText = stringResource(
      StringsR.string.pref_sleep_knock_threshold_value,
      thresholdLevel,
      SleepTimerPreference.MAX_KNOCK_THRESHOLD_LEVEL,
    )
    Slider(
      modifier = Modifier.accessibleSlider(
        label = stringResource(StringsR.string.pref_sleep_knock_threshold),
        valueDescription = thresholdText,
      ),
      value = thresholdLevel.toFloat(),
      onValueChange = { onThresholdChange(it.roundToInt()) },
      valueRange = SleepTimerPreference.MIN_KNOCK_THRESHOLD_LEVEL.toFloat()..SleepTimerPreference.MAX_KNOCK_THRESHOLD_LEVEL.toFloat(),
      steps = SleepTimerPreference.MAX_KNOCK_THRESHOLD_LEVEL -
        SleepTimerPreference.MIN_KNOCK_THRESHOLD_LEVEL - 1,
    )
    Text(
      text = stringResource(StringsR.string.pref_sleep_knock_threshold_info),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (metering && hasPermission) {
      // Cold flow: it opens the microphone when this row starts collecting and releases it the
      // moment the row leaves composition or metering is toggled off. Remembered on the grant too:
      // the detector answers an empty flow while RECORD_AUDIO is missing, so the flow captured
      // before the permission dialog would never meter anything.
      val levelFlow = remember(meter, metering, hasPermission) { meter() }
      val audioLevel by levelFlow.collectAsState(initial = 0.0)
      KnockMeterBar(
        audioLevel = audioLevel,
        thresholdFraction = SleepTimerPreference.knockThresholdFraction(thresholdLevel),
        modifier = Modifier.padding(top = 12.dp),
      )
      Text(
        text = stringResource(StringsR.string.pref_sleep_knock_meter_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
      )
    }
  }
}

@Composable
private fun KnockMeterBar(
  audioLevel: Double,
  thresholdFraction: Float,
  modifier: Modifier = Modifier,
) {
  val track = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
  val loud = MaterialTheme.colorScheme.primary
  val quiet = MaterialTheme.colorScheme.secondary
  val mark = MaterialTheme.colorScheme.onSurface
  Canvas(modifier.fillMaxWidth().height(8.dp)) {
    val radius = CornerRadius(size.height / 2, size.height / 2)
    drawRoundRect(color = track, cornerRadius = radius)
    val level = audioLevel.toFloat().coerceIn(0f, 1f)
    drawRoundRect(
      color = if (level >= thresholdFraction) loud else quiet,
      size = Size(size.width * level, size.height),
      cornerRadius = radius,
    )
    val x = size.width * thresholdFraction
    drawLine(
      color = mark,
      start = Offset(x, 0f),
      end = Offset(x, size.height),
      strokeWidth = 3.dp.toPx(),
    )
  }
}
