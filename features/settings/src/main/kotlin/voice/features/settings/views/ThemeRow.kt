package voice.features.settings.views

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import voice.core.data.ThemeMode
import voice.core.strings.R as StringsR

@Composable
internal fun ThemeRow(
  currentMode: ThemeMode,
  onClick: () -> Unit,
) {
  ListItem(
    modifier = Modifier
      .clickable(onClick = onClick)
      .fillMaxWidth(),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    leadingContent = {
      Icon(Icons.Outlined.DarkMode, contentDescription = null)
    },
    headlineContent = {
      Text(text = stringResource(StringsR.string.pref_theme))
    },
    trailingContent = {
      Text(stringResource(currentMode.toLabelRes()))
    },
  )
}

@Composable
internal fun ThemeDialog(
  currentMode: ThemeMode,
  onModeSelect: (ThemeMode) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(StringsR.string.pref_theme)) },
    text = {
      Column(Modifier.selectableGroup()) {
        ThemeMode.entries.forEach { mode ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .selectable(
                selected = mode == currentMode,
                onClick = { onModeSelect(mode) },
                role = Role.RadioButton,
              )
              .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(
              selected = mode == currentMode,
              onClick = null,
            )
            Text(
              text = stringResource(mode.toLabelRes()),
              modifier = Modifier.padding(start = 16.dp),
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(StringsR.string.close))
      }
    },
  )
}

private fun ThemeMode.toLabelRes(): Int = when (this) {
  ThemeMode.SYSTEM -> StringsR.string.theme_system
  ThemeMode.LIGHT -> StringsR.string.theme_light
  ThemeMode.DARK -> StringsR.string.theme_dark
  ThemeMode.BLACK -> StringsR.string.theme_black
}
