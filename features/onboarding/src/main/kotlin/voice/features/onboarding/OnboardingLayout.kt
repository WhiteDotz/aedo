package voice.features.onboarding

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

internal const val BOOKSHELF_ARTWORK_ASPECT_RATIO = 248F / 200F
internal const val COMPLETION_ARTWORK_ASPECT_RATIO = 760.52F / 442.08F

private const val ILLUSTRATION_HEIGHT_FRACTION = 0.36F
private const val ILLUSTRATION_WIDTH_FRACTION = 0.72F
private val IllustrationMaxWidth = 600.dp
private val IllustrationMaxHeight = 400.dp

/** Keeps onboarding artwork proportional and bounded by the real content box, not a fixed weight. */
internal fun onboardingIllustrationSize(
  availableWidth: Dp,
  availableHeight: Dp,
  aspectRatio: Float,
): DpSize {
  val maxHeight = minOf(availableHeight * ILLUSTRATION_HEIGHT_FRACTION, IllustrationMaxHeight)
  val width = minOf(
    availableWidth * ILLUSTRATION_WIDTH_FRACTION,
    IllustrationMaxWidth,
    maxHeight * aspectRatio,
  )
  return DpSize(width = width, height = width / aspectRatio)
}
