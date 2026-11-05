package voice.features.bookOverview.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import voice.core.data.remote.DownloadState
import voice.features.bookOverview.overview.RemoteItemState

/** What the card says about a book that lives on a server, before it is downloaded. */
internal fun RemoteItemState.icon(): ImageVector = when (state) {
  DownloadState.Downloading, DownloadState.Queued -> Icons.Outlined.Downloading
  DownloadState.Failed -> Icons.Outlined.CloudOff
  else -> Icons.Outlined.CloudDownload
}

/**
 * The download state over a cover the server provided: a small badge in the corner, on a scrim so it reads over
 * any artwork. Without a cover the state is the figure itself ([RemoteStateFigure]), never both at once.
 */
@Composable
internal fun RemoteBadge(
  remote: RemoteItemState,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), MaterialTheme.shapes.extraLarge)
      .padding(4.dp),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = remote.icon(),
      contentDescription = remote.statusLabel(),
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(2.dp),
    )
  }
}

/** The placeholder of a card with no artwork: the download state, with a ring while the bytes are on their way. */
@Composable
internal fun RemoteStateFigure(
  remote: RemoteItemState,
  modifier: Modifier = Modifier,
) {
  val progress = remote.progress
  Box(modifier, contentAlignment = Alignment.Center) {
    if (remote.state == DownloadState.Downloading && progress != null) {
      CircularProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxSize())
    } else {
      Icon(
        imageVector = remote.icon(),
        contentDescription = remote.statusLabel(),
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxSize(0.6f),
      )
    }
  }
}
