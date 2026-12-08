package voice.features.playbackScreen.view

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import voice.core.data.BookId
import voice.core.ui.ImmutableFile
import voice.core.ui.sharedBookCover
import voice.core.strings.R as StringsR
import voice.core.ui.R as UiR

@Composable
internal fun Cover(
  bookId: BookId,
  sharedTransitionScope: SharedTransitionScope?,
  onClick: () -> Unit,
  cover: ImmutableFile?,
) {
  AsyncImage(
    modifier = Modifier
      .fillMaxSize()
      .sharedBookCover(bookId, sharedTransitionScope)
      .clip(RoundedCornerShape(20.dp))
      // A single tap toggles playback; double tap stays free for the system zoom gesture.
      .clickable(onClickLabel = stringResource(id = StringsR.string.play_pause)) { onClick() },
    contentScale = ContentScale.Crop,
    model = cover?.file,
    placeholder = painterResource(id = UiR.drawable.album_art),
    error = painterResource(id = UiR.drawable.album_art),
    contentDescription = stringResource(id = StringsR.string.cover),
  )
}
