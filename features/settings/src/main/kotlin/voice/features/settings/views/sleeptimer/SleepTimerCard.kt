package voice.features.settings.views.sleeptimer

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import voice.core.data.sleeptimer.SleepZoneMode
import voice.core.ui.VoiceTheme
import voice.features.settings.SettingsListener
import voice.features.settings.SettingsViewState
import voice.core.strings.R as StringsR

@Composable
internal fun SleepTimerCard(
  autoSleepTimer: SettingsViewState.AutoSleepTimerViewState,
  autoResetEnabled: Boolean,
  sleep: SettingsViewState.SleepSettingsViewState,
  knockMeter: () -> Flow<Double>,
  listener: SettingsListener,
) {
  Column(modifier = Modifier.padding(vertical = 8.dp)) {
    AutoSleepTimerRow(
      autoSleepTimer = autoSleepTimer.enabled,
      start = autoSleepTimer.startTime,
      end = autoSleepTimer.endTime,
      toggleAutoSleepTimer = listener::setAutoSleepTimer,
    )
    Row(Modifier.padding(start = 44.dp, end = 8.dp)) {
      AutoSleepTimerSetting(
        time = autoSleepTimer.startTime,
        label = stringResource(StringsR.string.auto_sleep_timer_start),
        enabled = autoSleepTimer.enabled,
        setAutoSleepTime = listener::setAutoSleepTimerStart,
      )
      AutoSleepTimerSetting(
        time = autoSleepTimer.endTime,
        label = stringResource(StringsR.string.auto_sleep_timer_end),
        enabled = autoSleepTimer.enabled,
        setAutoSleepTime = listener::setAutoSleepTimerEnd,
      )
    }
    Divider()
    ListItem(
      modifier = Modifier.clickable(enabled = autoSleepTimer.enabled) {
        listener.onAutoSleepTimerDurationClick()
      },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = {
        Text(text = stringResource(StringsR.string.auto_sleep_timer_duration_label))
      },
      trailingContent = {
        Text(
          text = pluralStringResource(
            StringsR.plurals.minutes,
            autoSleepTimer.duration.inWholeMinutes.toInt(),
            autoSleepTimer.duration.inWholeMinutes.toInt(),
          ),
          style = MaterialTheme.typography.bodyLarge,
          color = if (autoSleepTimer.enabled) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
          },
        )
      },
    )
    Divider()
    ListItem(
      modifier = Modifier.toggleable(
        value = autoResetEnabled,
        role = Role.Switch,
        onValueChange = listener::setSleepTimerAutoReset,
      ),
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = {
        Text(text = stringResource(StringsR.string.pref_sleep_timer_auto_reset))
      },
      trailingContent = {
        Row {
          IconButton(onClick = listener::onSleepTimerAutoResetInfoClick) {
            Icon(
              imageVector = Icons.Outlined.Info,
              contentDescription = stringResource(StringsR.string.pref_sleep_timer_info),
            )
          }
          Switch(
            checked = autoResetEnabled,
            onCheckedChange = null,
          )
        }
      },
    )
    Divider()

    // Fade out: how long the volume takes to reach zero before the pause.
    ListItem(
      modifier = Modifier.clickable { listener.onSleepFadeOutClick() },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = { Text(stringResource(StringsR.string.pref_sleep_fade_out)) },
      supportingContent = { Text(stringResource(StringsR.string.pref_sleep_fade_out_info)) },
      trailingContent = {
        Text(
          text = pluralStringResource(
            StringsR.plurals.seconds,
            sleep.fadeOutSeconds,
            sleep.fadeOutSeconds,
          ),
          style = MaterialTheme.typography.bodyLarge,
        )
      },
    )

    // The tail: the part that plays after the listener is probably gone.
    ListItem(
      modifier = Modifier.clickable { listener.onSleepTailClick() },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = { Text(stringResource(StringsR.string.pref_sleep_tail)) },
      supportingContent = {
        Column {
          Text(stringResource(StringsR.string.pref_sleep_tail_info))
          Text(
            text = when (sleep.tailMode) {
              SleepZoneMode.PERCENT -> stringResource(
                StringsR.string.pref_sleep_tail_percent,
                sleep.countedPercent,
                100 - sleep.countedPercent,
              )
              SleepZoneMode.TIME -> pluralStringResource(
                StringsR.plurals.pref_sleep_tail_minutes,
                sleep.uncountedMinutes,
                sleep.uncountedMinutes,
              )
            },
            color = MaterialTheme.colorScheme.primary,
          )
        }
      },
    )

    ListItem(
      modifier = Modifier.clickable { listener.onSleepWakeWindowClick() },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = { Text(stringResource(StringsR.string.pref_sleep_wake_window)) },
      trailingContent = {
        Text(
          text = pluralStringResource(
            StringsR.plurals.minutes,
            sleep.wakeWindowMinutes,
            sleep.wakeWindowMinutes,
          ),
          style = MaterialTheme.typography.bodyLarge,
        )
      },
    )

    ListItem(
      modifier = Modifier.clickable { listener.onSleepExtensionClick() },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
      headlineContent = { Text(stringResource(StringsR.string.pref_sleep_extension)) },
      trailingContent = {
        Text(
          text = if (sleep.extensionMinutes == 0) {
            stringResource(StringsR.string.pref_sleep_extension_same)
          } else {
            pluralStringResource(StringsR.plurals.minutes, sleep.extensionMinutes, sleep.extensionMinutes)
          },
          style = MaterialTheme.typography.bodyLarge,
        )
      },
    )

    SwitchRow(
      label = stringResource(StringsR.string.pref_sleep_shake),
      checked = sleep.shakeEnabled,
      onCheckedChange = listener::setSleepShakeEnabled,
    )

    KnockRow(
      checked = sleep.knockEnabled,
      onCheckedChange = listener::setSleepKnockEnabled,
    )

    if (sleep.knockEnabled) {
      KnockThresholdRow(
        thresholdLevel = sleep.knockThresholdLevel,
        meter = knockMeter,
        onThresholdChange = listener::setSleepKnockThreshold,
      )
    }
  }
}

@Composable
private fun KnockRow(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  val context = LocalContext.current
  val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    onCheckedChange(granted)
  }
  ListItem(
    modifier = Modifier.toggleable(
      value = checked,
      role = Role.Switch,
      onValueChange = { wanted ->
        if (!wanted) {
          onCheckedChange(false)
          return@toggleable
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
          PackageManager.PERMISSION_GRANTED
        if (granted) onCheckedChange(true) else requestPermission.launch(Manifest.permission.RECORD_AUDIO)
      },
    ),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    headlineContent = { Text(stringResource(StringsR.string.pref_sleep_knock)) },
    supportingContent = { Text(stringResource(StringsR.string.pref_sleep_knock_info)) },
    trailingContent = {
      Switch(
        checked = checked,
        onCheckedChange = null,
      )
    },
  )
}

@Composable
private fun SwitchRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  ListItem(
    modifier = Modifier.toggleable(
      value = checked,
      role = Role.Switch,
      onValueChange = onCheckedChange,
    ),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    headlineContent = { Text(label) },
    trailingContent = {
      Switch(
        checked = checked,
        onCheckedChange = null,
      )
    },
  )
}

@Composable
private fun Divider() {
  HorizontalDivider(
    modifier = Modifier.padding(vertical = 8.dp),
    color = MaterialTheme.colorScheme.outlineVariant,
  )
}

@Composable
@Preview
private fun SleepTimerCardPreview() {
  VoiceTheme {
    SleepTimerCard(
      autoSleepTimer = SettingsViewState.AutoSleepTimerViewState.preview(),
      autoResetEnabled = true,
      sleep = SettingsViewState.SleepSettingsViewState(),
      knockMeter = { emptyFlow() },
      listener = SettingsListener.noop(),
    )
  }
}
