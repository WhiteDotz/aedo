package voice.features.playbackScreen.view

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import voice.core.data.PlaybackToolbarAction
import voice.core.strings.R
import voice.core.ui.formatTime
import voice.features.playbackScreen.BookPlayViewState

@Composable
internal fun BookPlayAppBar(
  viewState: BookPlayViewState,
  onSleepTimerClick: () -> Unit,
  onBookmarkClick: () -> Unit,
  onBookmarkLongClick: () -> Unit,
  onSpeedChangeClick: () -> Unit,
  onSkipSilenceClick: () -> Unit,
  onVolumeBoostClick: () -> Unit,
  onListeningLogClick: () -> Unit,
  onCharacterListClick: () -> Unit,
  onCustomizeToolbarClick: () -> Unit,
  onCloseClick: () -> Unit,
  twoPaneLayout: Boolean,
  onEditChapterNamesClick: (() -> Unit)? = null,
) {
  val (pinnedActions, overflowActions) = partitionToolbarActions(
    pinnedActions = viewState.toolbarActions,
    chapterFixAvailable = onEditChapterNamesClick != null,
    characterListEnabled = viewState.showCharacterList,
  )
  val onActionClick: (PlaybackToolbarAction) -> Unit = { action ->
    when (action) {
      PlaybackToolbarAction.BOOKMARKS -> onBookmarkClick()
      PlaybackToolbarAction.CHARACTER_LIST -> onCharacterListClick()
      PlaybackToolbarAction.PLAYBACK_SPEED -> onSpeedChangeClick()
      PlaybackToolbarAction.CHAPTER_FIX -> onEditChapterNamesClick?.invoke()
      PlaybackToolbarAction.LISTENING_LOG -> onListeningLogClick()
    }
  }

  val appBarActions: @Composable RowScope.() -> Unit = {
    val sleepTimerOn = viewState.sleepTimerState !is BookPlayViewState.SleepTimerViewState.Disabled
    val sleepLeft = when (val state = viewState.sleepTimerState) {
      is BookPlayViewState.SleepTimerViewState.Enabled.WithDuration -> formatTime(state.leftDuration.inWholeMilliseconds)
      is BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter -> state.chaptersRemaining.toString()
      BookPlayViewState.SleepTimerViewState.Disabled -> null
    }
    val sleepTimerLabel = stringResource(id = R.string.action_sleep)
    val sleepTimerStatus = sleepTimerStateDescription(LocalResources.current, viewState.sleepTimerState)
    TextButton(
      onClick = onSleepTimerClick,
      modifier = Modifier.semantics {
        contentDescription = sleepTimerLabel
        stateDescription = sleepTimerStatus
      },
      contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
      Icon(
        // Hollow moon when off, filled when on, plus the time it has left: a crossed-out moon read as
        // "turned off" while the timer was running, and the badge alone lives on the cover.
        imageVector = if (sleepTimerOn) Icons.Filled.Bedtime else Icons.Outlined.Bedtime,
        contentDescription = null,
        tint = if (sleepTimerOn) MaterialTheme.colorScheme.primary else LocalContentColor.current,
      )
      sleepLeft?.let {
        Spacer(Modifier.width(4.dp))
        Text(
          text = it,
          style = MaterialTheme.typography.labelMedium,
          // The visual seconds/chapters count is meaningless alone; the button's stateDescription says it.
          modifier = Modifier.clearAndSetSemantics {},
        )
      }
    }
    pinnedActions.forEach { action ->
      when (action) {
        PlaybackToolbarAction.BOOKMARKS -> {
          // Not an IconButton: long-press adds a quick bookmark without leaving the screen.
          Box(
            modifier = Modifier
              .size(48.dp)
              .combinedClickable(
                onClick = onBookmarkClick,
                onLongClick = onBookmarkLongClick,
                onClickLabel = stringResource(id = action.labelRes),
                onLongClickLabel = stringResource(id = R.string.bookmark_add_named),
                role = Role.Button,
                indication = ripple(bounded = false, radius = 24.dp),
                interactionSource = remember { MutableInteractionSource() },
              ),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = action.icon,
              contentDescription = stringResource(id = action.labelRes),
            )
          }
        }
        PlaybackToolbarAction.CHARACTER_LIST -> {
          IconButton(onClick = onCharacterListClick) {
            BadgedBox(
              badge = {
                if (viewState.characterCount > 0) {
                  Badge()
                }
              },
            ) {
              Icon(
                imageVector = action.icon,
                contentDescription = stringResource(id = action.labelRes),
              )
            }
          }
        }
        else -> {
          IconButton(onClick = { onActionClick(action) }) {
            Icon(
              imageVector = action.icon,
              contentDescription = stringResource(id = action.labelRes),
            )
          }
        }
      }
    }
    OverflowMenu(
      skipSilence = viewState.skipSilence,
      onSkipSilenceClick = onSkipSilenceClick,
      onVolumeBoostClick = onVolumeBoostClick,
      overflowActions = overflowActions,
      onActionClick = onActionClick,
      // Keep quick bookmark visible in the overflow menu in addition to long-pressing the pinned icon.
      onQuickBookmarkClick = onBookmarkLongClick,
      onCustomizeToolbarClick = onCustomizeToolbarClick,
    )
  }
  if (twoPaneLayout) {
    TopAppBar(
      navigationIcon = {
        CloseIcon(onCloseClick)
      },
      actions = appBarActions,
      title = {
        AppBarTitle(viewState.title)
      },
    )
  } else {
    LargeTopAppBar(
      navigationIcon = {
        CloseIcon(onCloseClick)
      },
      actions = appBarActions,
      title = {
        AppBarTitle(viewState.title)
      },
    )
  }
}
