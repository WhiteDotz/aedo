package voice.features.playbackScreen

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import voice.core.foldersync.PendingTakeOver

/** Announces each take-over notice with an undo action; [onConsume] tells the view model the notice was taken. */
@Composable
internal fun TakeOverSnackbarEffect(
  notices: StateFlow<TakeOverNotice?>,
  snackbarHostState: SnackbarHostState,
  message: (TakeOverNotice) -> String,
  undoLabel: String,
  onConsume: () -> Unit,
  onUndo: (PendingTakeOver) -> Unit,
) {
  val currentMessage by rememberUpdatedState(message)
  val currentOnConsume by rememberUpdatedState(onConsume)
  val currentOnUndo by rememberUpdatedState(onUndo)
  // One long-lived effect: clearing the notice (onConsume) must not cancel the snackbar it is showing.
  LaunchedEffect(notices, snackbarHostState) {
    notices.filterNotNull().collect { notice ->
      currentOnConsume()
      val result = snackbarHostState.showSnackbar(
        message = currentMessage(notice),
        duration = SnackbarDuration.Long,
        actionLabel = undoLabel,
      )
      if (result == SnackbarResult.ActionPerformed) currentOnUndo(notice.taken)
    }
  }
}
