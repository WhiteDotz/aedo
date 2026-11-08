package voice.features.playbackScreen.view

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

@Composable
internal fun AppBarTitle(title: String) {
  // No marquee: a title that slides sideways is unreadable at a glance. Two lines, then ellipsis.
  Text(
    text = title,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
  )
}
