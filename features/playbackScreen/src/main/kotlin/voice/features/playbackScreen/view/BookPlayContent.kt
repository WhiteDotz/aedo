package voice.features.playbackScreen.view

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import voice.core.data.BookId
import voice.features.playbackScreen.BookPlayViewState
import kotlin.time.Duration

@Composable
internal fun BookPlayContent(
  bookId: BookId,
  sharedTransitionScope: SharedTransitionScope?,
  contentPadding: PaddingValues,
  viewState: BookPlayViewState,
  onPlayClick: () -> Unit,
  onRewindClick: () -> Unit,
  onFastForwardClick: () -> Unit,
  onSkipLongClick: () -> Unit = {},
  onSeek: (Duration) -> Unit,
  onSkipToNext: () -> Unit,
  onSkipToPrevious: () -> Unit,
  onCurrentChapterClick: () -> Unit,
  twoPaneLayout: Boolean,
) {
  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .padding(contentPadding),
    contentAlignment = Alignment.TopCenter,
  ) {
    val fontScale = LocalDensity.current.fontScale
    val availableHeight = maxHeight
    if (twoPaneLayout) {
      Row(Modifier.fillMaxSize()) {
        CoverRow(
          bookId = bookId,
          sharedTransitionScope = sharedTransitionScope,
          cover = viewState.cover,
          onPlayClick = onPlayClick,
          sleepTimerState = viewState.sleepTimerState,
          modifier = Modifier
            .fillMaxHeight()
            .weight(1F)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        )
        BoxWithConstraints(
          modifier = Modifier
            .fillMaxHeight()
            .weight(1F),
          contentAlignment = Alignment.Center,
        ) {
          val paneHeight = this.maxHeight
          Column(
            modifier = Modifier
              .widthIn(max = PLAYBACK_MAX_CONTENT_WIDTH_DP.dp)
              .fillMaxWidth()
              .verticalScroll(rememberScrollState())
              .heightIn(min = paneHeight),
            verticalArrangement = Arrangement.Center,
          ) {
            PlaybackControls(
              viewState = viewState,
              onPlayClick = onPlayClick,
              onRewindClick = onRewindClick,
              onFastForwardClick = onFastForwardClick,
              onSkipLongClick = onSkipLongClick,
              onSeek = onSeek,
              onSkipToNext = onSkipToNext,
              onSkipToPrevious = onSkipToPrevious,
              onCurrentChapterClick = onCurrentChapterClick,
              chapterTopSpacing = 0.dp,
            )
          }
        }
      }
    } else if (shouldScrollPlayback(maxHeight = availableHeight, fontScale = fontScale)) {
      val coverHeight = scrollableCoverHeight(availableHeight = availableHeight, fontScale = fontScale)
      Column(
        modifier = Modifier
          .widthIn(max = PLAYBACK_MAX_CONTENT_WIDTH_DP.dp)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .heightIn(min = availableHeight),
        verticalArrangement = Arrangement.Center,
      ) {
        CoverRow(
          bookId = bookId,
          sharedTransitionScope = sharedTransitionScope,
          cover = viewState.cover,
          onPlayClick = onPlayClick,
          sleepTimerState = viewState.sleepTimerState,
          modifier = Modifier
            .fillMaxWidth()
            .height(coverHeight)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
        PlaybackControls(
          viewState = viewState,
          onPlayClick = onPlayClick,
          onRewindClick = onRewindClick,
          onFastForwardClick = onFastForwardClick,
          onSkipLongClick = onSkipLongClick,
          onSeek = onSeek,
          onSkipToNext = onSkipToNext,
          onSkipToPrevious = onSkipToPrevious,
          onCurrentChapterClick = onCurrentChapterClick,
          chapterTopSpacing = 16.dp,
        )
        Spacer(modifier = Modifier.size(24.dp))
      }
    } else {
      Column(
        modifier = Modifier
          .widthIn(max = PLAYBACK_MAX_CONTENT_WIDTH_DP.dp)
          .fillMaxSize(),
      ) {
        CoverRow(
          bookId = bookId,
          sharedTransitionScope = sharedTransitionScope,
          cover = viewState.cover,
          onPlayClick = onPlayClick,
          sleepTimerState = viewState.sleepTimerState,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1F)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
        PlaybackControls(
          viewState = viewState,
          onPlayClick = onPlayClick,
          onRewindClick = onRewindClick,
          onFastForwardClick = onFastForwardClick,
          onSkipLongClick = onSkipLongClick,
          onSeek = onSeek,
          onSkipToNext = onSkipToNext,
          onSkipToPrevious = onSkipToPrevious,
          onCurrentChapterClick = onCurrentChapterClick,
          chapterTopSpacing = 16.dp,
        )
        Spacer(modifier = Modifier.size(24.dp))
      }
    }
  }
}

@Composable
private fun PlaybackControls(
  viewState: BookPlayViewState,
  onPlayClick: () -> Unit,
  onRewindClick: () -> Unit,
  onFastForwardClick: () -> Unit,
  onSkipLongClick: () -> Unit,
  onSeek: (Duration) -> Unit,
  onSkipToNext: () -> Unit,
  onSkipToPrevious: () -> Unit,
  onCurrentChapterClick: () -> Unit,
  chapterTopSpacing: Dp,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    viewState.chapterName?.let { chapterName ->
      if (chapterTopSpacing > 0.dp) {
        Spacer(modifier = Modifier.size(chapterTopSpacing))
      }
      ChapterRow(
        chapterName = chapterName,
        nextPreviousVisible = viewState.showPreviousNextButtons,
        onSkipToNext = onSkipToNext,
        onSkipToPrevious = onSkipToPrevious,
        onCurrentChapterClick = onCurrentChapterClick,
      )
    }
    Spacer(modifier = Modifier.size(20.dp))
    SliderRow(
      duration = viewState.duration,
      playedTime = viewState.playedTime,
      listenedFraction = viewState.listenedFraction,
      timerFraction = viewState.timerFraction,
      onSeek = onSeek,
    )
    Spacer(modifier = Modifier.size(16.dp))
    PlaybackRow(
      playing = viewState.playing,
      onPlayClick = onPlayClick,
      onRewindClick = onRewindClick,
      onFastForwardClick = onFastForwardClick,
      seekSeconds = viewState.seekSeconds,
      onSkipLongClick = onSkipLongClick,
    )
  }
}
