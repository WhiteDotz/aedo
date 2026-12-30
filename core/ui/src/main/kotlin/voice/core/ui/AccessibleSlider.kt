package voice.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * Names a Material Slider and gives it a spoken value while keeping the Slider's own
 * ProgressBarRangeInfo and setProgress semantics intact. Without this TalkBack announces a bare
 * percentage with no hint of what the slider changes.
 */
fun Modifier.accessibleSlider(
  label: String,
  valueDescription: String,
): Modifier = semantics {
  contentDescription = label
  stateDescription = valueDescription
}
