package voice.features.playbackScreen.view

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val COVER_ASPECT_RATIO = 2F / 3F
internal const val MAX_COVER_WIDTH_DP = 360F
internal const val PLAYBACK_MAX_CONTENT_WIDTH_DP = 560F
internal const val PLAYBACK_SCROLL_HEIGHT_THRESHOLD_DP = 520F
internal const val PLAYBACK_LARGE_FONT_SCALE = 1.3F
private const val SCROLL_COVER_MIN_HEIGHT_DP = 160F
private const val SCROLL_COVER_MAX_HEIGHT_DP = 420F

/** A two-pane player needs horizontal room; width and height, not the device's orientation flag, decide it. */
internal fun isTwoPanePlayback(
  maxWidth: Dp,
  maxHeight: Dp,
): Boolean = maxWidth > maxHeight

/** Short windows and large text cannot share the viewport with the cover; the content has to scroll. */
internal fun shouldScrollPlayback(
  maxHeight: Dp,
  fontScale: Float,
): Boolean = maxHeight < PLAYBACK_SCROLL_HEIGHT_THRESHOLD_DP.dp || fontScale >= PLAYBACK_LARGE_FONT_SCALE

/**
 * Largest 2:3 frame that fits in [maxWidth] x [maxHeight], capped so a tablet does not turn a
 * phone cover into a billboard.
 */
internal fun coverFrameWidth(
  maxWidth: Dp,
  maxHeight: Dp,
): Dp {
  val cappedWidth = maxWidth.coerceAtMost(MAX_COVER_WIDTH_DP.dp)
  val heightLimitedWidth = maxHeight * COVER_ASPECT_RATIO
  return minOf(cappedWidth, heightLimitedWidth).coerceAtLeast(0.dp)
}

/** Cover height inside the scrollable single-pane layout: leaves room for controls and shrinks with large text. */
internal fun scrollableCoverHeight(
  availableHeight: Dp,
  fontScale: Float,
): Dp {
  val height = availableHeight * 0.55F / fontScale.coerceAtLeast(1F)
  return height.coerceIn(SCROLL_COVER_MIN_HEIGHT_DP.dp, SCROLL_COVER_MAX_HEIGHT_DP.dp)
}
