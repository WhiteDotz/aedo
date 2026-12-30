package voice.features.playbackScreen.view

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLayoutTest {

  @Test
  fun `cover keeps a 2 by 3 frame inside the available space`() {
    // Phone portrait: width wins, height follows 2:3.
    assertDp(360.dp, coverFrameWidth(maxWidth = 360.dp, maxHeight = 540.dp))
    // Short window: height limits the frame instead of cropping the cover.
    assertDp(240.dp, coverFrameWidth(maxWidth = 360.dp, maxHeight = 360.dp))
    // Large screen: the frame is capped so a tablet does not stretch the cover.
    assertDp(360.dp, coverFrameWidth(maxWidth = 800.dp, maxHeight = 1200.dp))
    // Landscape half-panel: height wins.
    assertDp(200.dp, coverFrameWidth(maxWidth = 400.dp, maxHeight = 300.dp))
    assertDp(0.dp, coverFrameWidth(maxWidth = 0.dp, maxHeight = 500.dp))
  }

  @Test
  fun `two pane layout follows the window shape, not an orientation flag`() {
    assertTrue(isTwoPanePlayback(maxWidth = 1280.dp, maxHeight = 800.dp))
    assertTrue(isTwoPanePlayback(maxWidth = 640.dp, maxHeight = 360.dp))
    // Foldable/unfolded tablet in portrait stays single-pane.
    assertFalse(isTwoPanePlayback(maxWidth = 800.dp, maxHeight = 1280.dp))
    assertFalse(isTwoPanePlayback(maxWidth = 393.dp, maxHeight = 852.dp))
  }

  @Test
  fun `short windows and large text scroll instead of clipping controls`() {
    assertTrue(shouldScrollPlayback(maxHeight = 480.dp, fontScale = 1f))
    assertFalse(shouldScrollPlayback(maxHeight = 700.dp, fontScale = 1f))
    assertTrue(shouldScrollPlayback(maxHeight = 700.dp, fontScale = 1.3f))
    assertTrue(shouldScrollPlayback(maxHeight = 700.dp, fontScale = 2f))
  }

  @Test
  fun `scrollable cover shrinks for large text and stays bounded`() {
    assertTrue(scrollableCoverHeight(availableHeight = 700.dp, fontScale = 1f) <= 420.dp)
    assertTrue(scrollableCoverHeight(availableHeight = 700.dp, fontScale = 2f) <= 200.dp)
    assertTrue(scrollableCoverHeight(availableHeight = 200.dp, fontScale = 2f) >= 160.dp)
    assertDp(420.dp, scrollableCoverHeight(availableHeight = 1000.dp, fontScale = 1f))
  }

  private fun assertDp(
    expected: Dp,
    actual: Dp,
  ) {
    assertEquals(expected.value, actual.value, 0.001f)
  }
}
