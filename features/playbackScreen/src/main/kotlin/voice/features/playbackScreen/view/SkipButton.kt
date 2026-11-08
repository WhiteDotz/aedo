package voice.features.playbackScreen.view

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.strings.R

@Composable
internal fun SkipButton(
  forward: Boolean,
  onClick: () -> Unit,
  seconds: Int,
  onLongClick: () -> Unit,
  enabled: Boolean = true,
) {
  Box(
    modifier = Modifier
      .combinedClickable(
        enabled = enabled,
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(bounded = false),
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.pref_seek_time),
      )
      .size(48.dp),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      modifier = Modifier
        .fillMaxSize()
        .scale(scaleX = if (forward) -1f else 1F, scaleY = 1f),
      imageVector = Icons.AutoMirrored.Filled.Undo,
      contentDescription = null,
    )
    // Under the arc, not on top of it: the number used to cross the stroke and both became unreadable.
    Text(
      text = "$seconds",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.padding(top = 14.dp),
    )
  }
}
