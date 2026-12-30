package voice.features.playbackScreen.view

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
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
  val label = pluralStringResource(
    if (forward) R.plurals.skip_forward_seconds else R.plurals.skip_back_seconds,
    seconds,
    seconds,
  )
  val layoutDirection = LocalLayoutDirection.current
  Box(
    modifier = Modifier
      .size(48.dp)
      .semantics { contentDescription = label }
      .combinedClickable(
        enabled = enabled,
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(bounded = false),
        onClickLabel = label,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.pref_seek_time),
      ),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      modifier = Modifier
        .fillMaxSize()
        // AutoMirrored.Undo points left in LTR and right in RTL; cancel that mirror so rewind
        // always points left and forward always points right, in both layout directions.
        .scale(scaleX = skipIconScaleX(forward = forward, layoutDirection = layoutDirection), scaleY = 1f),
      imageVector = Icons.AutoMirrored.Filled.Undo,
      contentDescription = null,
    )
    // Under the arc, not on top of it: the number used to cross the stroke and both became unreadable.
    Text(
      text = "$seconds",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier
        .padding(top = 14.dp)
        .clearAndSetSemantics {},
    )
  }
}

internal fun skipIconScaleX(
  forward: Boolean,
  layoutDirection: LayoutDirection,
): Float {
  val alreadyMirrored = layoutDirection == LayoutDirection.Rtl
  return if (forward != alreadyMirrored) -1f else 1f
}
