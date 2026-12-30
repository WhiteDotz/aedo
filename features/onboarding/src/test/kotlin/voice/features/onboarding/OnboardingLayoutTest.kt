package voice.features.onboarding

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingLayoutTest {

  @Test
  fun `square illustration shrinks with the available height`() {
    val short = onboardingIllustrationSize(availableWidth = 360.dp, availableHeight = 400.dp, aspectRatio = 1F)
    val tall = onboardingIllustrationSize(availableWidth = 360.dp, availableHeight = 800.dp, aspectRatio = 1F)

    assertEquals(144f, short.width.value, 0.001f)
    assertEquals(short.width, short.height)
    assertTrue(tall.width > short.width)
    assertEquals(tall.width, tall.height)
  }

  @Test
  fun `wide illustration keeps its aspect ratio and fits the content width`() {
    val size = onboardingIllustrationSize(
      availableWidth = 360.dp,
      availableHeight = 800.dp,
      aspectRatio = COMPLETION_ARTWORK_ASPECT_RATIO,
    )

    assertTrue(size.width <= 360.dp * 0.72f + 0.001.dp)
    assertEquals(size.width.value / COMPLETION_ARTWORK_ASPECT_RATIO, size.height.value, 0.001f)
  }

  @Test
  fun `large screens cap the illustration instead of stretching it`() {
    val size = onboardingIllustrationSize(
      availableWidth = 1200.dp,
      availableHeight = 1600.dp,
      aspectRatio = 1F,
    )

    assertEquals(400f, size.width.value, 0.001f)
    assertEquals(400f, size.height.value, 0.001f)
  }

  @Test
  fun `short landscape keeps artwork small instead of clipping the text`() {
    val size = onboardingIllustrationSize(
      availableWidth = 800.dp,
      availableHeight = 240.dp,
      aspectRatio = BOOKSHELF_ARTWORK_ASPECT_RATIO,
    )

    assertTrue(size.height <= 240.dp * 0.36f + 0.001.dp)
  }
}
