package voice.core.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import voice.core.strings.R

/**
 * Compact localized duration with its units spelled as words instead of a bare clock: "1:04"
 * is ambiguous while reading, "1 h 4 min" is not.
 */
fun formatDuration(
  context: Context,
  ms: Long,
): String {
  val hours = ms / 3_600_000
  val minutes = (ms % 3_600_000) / 60_000
  val seconds = (ms % 60_000) / 1_000
  return when {
    hours > 0 -> context.getString(R.string.duration_hours_minutes, hours, minutes)
    minutes > 0 -> context.getString(R.string.duration_minutes_seconds, minutes, seconds)
    seconds > 0 -> context.getString(R.string.duration_seconds, seconds)
    else -> context.getString(R.string.duration_zero)
  }
}

@Composable
fun formatDuration(ms: Long): String = formatDuration(LocalContext.current, ms)
