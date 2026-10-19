package voice.features.playbackScreen

import androidx.compose.material3.SnackbarHostState
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.foldersync.PendingTakeOver
import voice.core.foldersync.TakenOverPosition
import java.time.Instant

class TakeOverSnackbarEffectTest {

  private val notice = TakeOverNotice(
    taken = PendingTakeOver(
      bookId = BookId("book"),
      from = TakenOverPosition(ChapterId("ch1"), positionInChapter = 29_092, playedAt = Instant.EPOCH),
      fromSpeed = 1f,
      to = TakenOverPosition(ChapterId("ch1"), positionInChapter = 120_000, playedAt = Instant.EPOCH),
      speed = 1f,
      deviceLabel = "prueba · phone",
    ),
    chapterNumber = 1,
    position = 120_000,
  )

  @Test
  fun `the snackbar stays on screen after the view model clears the notice`() = runTest {
    // The view model clears the notice as soon as the screen takes it (onShown); the snackbar must survive that.
    val notices = MutableStateFlow<TakeOverNotice?>(notice)
    val host = SnackbarHostState()
    moleculeFlow(RecompositionMode.Immediate) {
      TakeOverSnackbarEffect(
        notices = notices,
        snackbarHostState = host,
        message = { "Jumped to ${it.taken.to.positionInChapter}" },
        undoLabel = "Undo",
        onConsume = { notices.value = null },
        onUndo = {},
      )
      host.currentSnackbarData?.visuals?.message
    }.test {
      awaitItem() shouldBe null
      awaitItem() shouldBe "Jumped to 120000"
      notices.value shouldBe null
      expectNoEvents()
    }
  }
}
