package voice.features.bookOverview.views

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import voice.core.ui.ImmutableFile
import voice.core.strings.R as StringsR
import voice.core.ui.R as UiR

/**
 * What is playing, always one tap away from the shelves. The bar answers the two questions the library screen
 * otherwise cannot: which book is sounding right now, and how far into it.
 */
@Composable
internal fun MiniPlayer(
  title: String,
  cover: ImmutableFile?,
  playing: Boolean,
  fraction: Float,
  onOpen: () -> Unit,
  onPlayPause: () -> Unit,
  onSeek: (Float) -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation = 3.dp,
  ) {
    Column(Modifier.navigationBarsPadding()) {
      // Seek on release only: every step of the drag would otherwise be a seek command to the player.
      var dragging by remember { mutableStateOf(false) }
      var dragged by remember { mutableFloatStateOf(0f) }
      Slider(
        value = if (dragging) dragged else fraction.coerceIn(0f, 1f),
        onValueChange = {
          dragging = true
          dragged = it
        },
        onValueChangeFinished = {
          onSeek(dragged)
          dragging = false
        },
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp),
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onOpen)
          .padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        AsyncImage(
          model = cover?.file,
          placeholder = painterResource(id = UiR.drawable.album_art),
          error = painterResource(id = UiR.drawable.album_art),
          contentScale = ContentScale.Crop,
          contentDescription = null,
          modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp)),
        )
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier
            .weight(1f)
            .padding(horizontal = 12.dp),
        )
        IconButton(onClick = onPlayPause) {
          Icon(
            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (playing) StringsR.string.pause else StringsR.string.play),
          )
        }
      }
    }
  }
}
