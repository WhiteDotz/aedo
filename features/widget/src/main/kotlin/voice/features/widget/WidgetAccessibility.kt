package voice.features.widget

import android.content.Context
import voice.core.strings.R as StringsR

internal fun widgetSkipLabel(
  context: Context,
  seconds: Int,
): String = context.getString(StringsR.string.widget_skip_label, seconds)

internal fun widgetPlayPauseDescription(
  context: Context,
  playing: Boolean,
): String = context.getString(if (playing) StringsR.string.pause else StringsR.string.play)
