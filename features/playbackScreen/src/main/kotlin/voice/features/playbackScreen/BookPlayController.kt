package voice.features.playbackScreen

import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.ui.formatTime
import voice.features.playbackScreen.view.BookPlayView
import voice.features.playbackScreen.view.PlaybackToolbarDialog
import voice.features.sleepTimer.SleepTimerDialog
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.navigation.SharedTransitionNavEntryProvider
import voice.core.strings.R as StringsR

@Composable
fun BookPlayScreen(
  bookId: BookId,
  modifier: Modifier = Modifier,
  sharedTransitionScope: SharedTransitionScope? = null,
) {
  val viewModel = retain(bookId.value) {
    rootGraphAs<BookPlayGraph>()
      .bookPlayViewModelFactory
      .create(bookId)
  }
  val snackbarHostState = remember { SnackbarHostState() }
  val dialogState = viewModel.dialogState.value
  val viewState = viewModel.viewState()
  if (viewState == null) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }
  val bookmarkAddedMessage = stringResource(StringsR.string.bookmark_added)
  val batteryOptimizationMessage = stringResource(StringsR.string.battery_optimization_rationale)
  val batteryOptimizationAction = stringResource(StringsR.string.battery_optimization_action)
  val undoLabel = stringResource(StringsR.string.sync_undo)
  val resources = LocalResources.current
  LaunchedEffect(viewModel) {
    viewModel.viewEffects.collect { viewEffect ->
      when (viewEffect) {
        BookPlayViewEffect.BookmarkAdded -> {
          snackbarHostState.showSnackbar(message = bookmarkAddedMessage)
        }
        BookPlayViewEffect.RequestIgnoreBatteryOptimization -> {
          val result = snackbarHostState.showSnackbar(
            message = batteryOptimizationMessage,
            duration = SnackbarDuration.Long,
            actionLabel = batteryOptimizationAction,
          )
          if (result == SnackbarResult.ActionPerformed) {
            viewModel.onBatteryOptimizationRequested()
          }
        }
      }
    }
  }
  TakeOverSnackbarEffect(
    notices = viewModel.takeOverNotice,
    snackbarHostState = snackbarHostState,
    message = { notice ->
      val from = notice.taken.deviceLabel?.let { resources.getString(StringsR.string.sync_took_over_from, it) }.orEmpty()
      resources.getString(
        StringsR.string.sync_took_over,
        notice.chapterNumber,
        formatTime(notice.position),
        from,
      )
    },
    undoLabel = undoLabel,
    onConsume = viewModel::takeOverNoticeShown,
    onUndo = viewModel::undoTakeOver,
  )
  BookPlayView(
    bookId = bookId,
    sharedTransitionScope = sharedTransitionScope,
    viewState = viewState,
    modifier = modifier,
    onPlayClick = viewModel::playPause,
    onFastForwardClick = viewModel::fastForward,
    onSkipLongClick = viewModel::onSkipAmountClick,
    onRewindClick = viewModel::rewind,
    onSeek = viewModel::seekTo,
    onBookmarkClick = viewModel::onBookmarkClick,
    onBookmarkLongClick = viewModel::onBookmarkLongClick,
    onSkipSilenceClick = viewModel::toggleSkipSilence,
    onSleepTimerClick = viewModel::toggleSleepTimer,
    onVolumeBoostClick = viewModel::onVolumeGainIconClick,
    onSpeedChangeClick = viewModel::onPlaybackSpeedIconClick,
    onListeningLogClick = viewModel::onListeningLogClick,
    onCharacterListClick = viewModel::onCharacterListClick,
    onCustomizeToolbarClick = viewModel::onCustomizeToolbarClick,
    onCloseClick = viewModel::onCloseClick,
    onSkipToNext = viewModel::next,
    onSkipToPrevious = viewModel::previous,
    onCurrentChapterClick = viewModel::onCurrentChapterClick,
    useLandscapeLayout = LocalConfiguration.current.orientation == ORIENTATION_LANDSCAPE,
    snackbarHostState = snackbarHostState,
    onEditChapterNamesClick = if (viewState.editChapterNamesVisible) viewModel::onEditChapterNamesClick else null,
  )
  if (dialogState != null) {
    when (dialogState) {
      BookPlayDialogViewState.SkipAmount -> {
        SkipAmountDialog(
          seconds = viewState.seekSeconds,
          onConfirm = viewModel::setSkipSeconds,
          onDismiss = viewModel::dismissDialog,
        )
      }
      is BookPlayDialogViewState.SpeedDialog -> {
        SpeedDialog(dialogState, viewModel)
      }
      is BookPlayDialogViewState.VolumeGainDialog -> {
        VolumeGainDialog(dialogState, viewModel)
      }
      is BookPlayDialogViewState.SelectChapterDialog -> {
        SelectChapterDialog(dialogState, viewModel)
      }
      BookPlayDialogViewState.ToolbarActions -> {
        PlaybackToolbarDialog(
          pinnedActions = viewState.toolbarActions,
          onActionToggle = viewModel::setToolbarAction,
          onDismiss = viewModel::dismissDialog,
          characterListEnabled = viewState.showCharacterList,
        )
      }
      is BookPlayDialogViewState.SleepResume -> {
        SleepResumeDialog(dialogState, viewModel)
      }
      is BookPlayDialogViewState.SleepTimer -> {
        SleepTimerDialog(
          viewState = dialogState.viewState,
          onDismiss = viewModel::dismissDialog,
          onIncrementSleepTime = viewModel::incrementSleepTime,
          onDecrementSleepTime = viewModel::decrementSleepTime,
          onAcceptSleepTime = viewModel::onAcceptSleepTime,
          onAcceptSleepAtEndOfChapter = viewModel::onAcceptSleepAtEndOfChapter,
          onIncrementChapterCount = viewModel::incrementChapterCount,
          onDecrementChapterCount = viewModel::decrementChapterCount,
          onCancelTimer = viewModel::cancelSleepTimer,
          onExtendByMinutes = viewModel::extendSleepTimer,
          onExtendByChapter = viewModel::extendSleepTimerChapter,
        )
      }
    }
  }
}

@ContributesTo(AppScope::class)
interface BookPlayGraph {
  val bookPlayViewModelFactory: BookPlayViewModel.Factory
}

@ContributesTo(AppScope::class)
interface BookPlayProvider {

  @Provides
  @IntoSet
  fun bookPlayNavEntryProvider(): NavEntryProvider<*> = SharedTransitionNavEntryProvider<Destination.Playback> { key, scope ->
    NavEntry(
      key = key,
      metadata = NavDisplay.transitionSpec { playerForwardTransition() } +
        NavDisplay.popTransitionSpec { playerBackTransition() } +
        NavDisplay.predictivePopTransitionSpec { _ -> playerBackTransition() },
    ) {
      BookPlayScreen(
        bookId = key.bookId,
        sharedTransitionScope = scope,
      )
    }
  }
}

private val emphasizedDecelerate = CubicBezierEasing(0.05F, 0.7F, 0.1F, 1F)
private val emphasizedAccelerate = CubicBezierEasing(0.3F, 0F, 0.8F, 0.15F)

private fun playerForwardTransition(): ContentTransform {
  return fadeIn(
    animationSpec = tween(durationMillis = 400, easing = emphasizedDecelerate),
  ) togetherWith fadeOut(
    animationSpec = tween(durationMillis = 200, easing = emphasizedAccelerate),
  )
}

private fun playerBackTransition(): ContentTransform {
  return fadeIn(
    animationSpec = tween(durationMillis = 250, easing = emphasizedDecelerate),
  ) togetherWith fadeOut(
    animationSpec = tween(durationMillis = 200, easing = emphasizedAccelerate),
  )
}
