package voice.app

import android.content.ComponentName
import android.content.Context
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.zacsweers.metro.Inject
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Test
import voice.core.common.rootGraphAs
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.LockscreenSecondaryTextMode
import voice.core.data.LockscreenSliderMode
import voice.core.data.MarkData
import voice.core.data.repo.BookContentRepo
import voice.core.data.repo.ChapterRepo
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.LockscreenSecondaryTextModeStore
import voice.core.data.store.LockscreenSliderModeStore
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.playback.session.PlaybackService
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * Headless check of the media session surface: no Activity, no Compose rule and no touch input.
 * Plays a synthetic book through PlaybackService, then drives pause, seek, play and reads the
 * chapter metadata through MediaController.
 */
class HeadlessPlaybackDeviceTest {

  @Inject
  lateinit var playerController: PlayerController

  @field:[Inject CurrentBookStore]
  lateinit var currentBookStore: DataStore<BookId?>

  @Inject
  lateinit var bookContentRepo: BookContentRepo

  @Inject
  lateinit var chapterRepo: ChapterRepo

  @Inject
  lateinit var playStateManager: PlayStateManager

  @Inject
  lateinit var scanner: MediaScanTrigger

  @field:[Inject LockscreenSliderModeStore]
  lateinit var lockscreenSliderModeStore: DataStore<LockscreenSliderMode>

  @field:[Inject LockscreenSecondaryTextModeStore]
  lateinit var lockscreenSecondaryTextModeStore: DataStore<LockscreenSecondaryTextMode>

  @Test
  fun mediaControllerPlaysPausesSeeksAndReportsChapterMetadata() = runBlocking {
    rootGraphAs<TestGraph>().inject(this@HeadlessPlaybackDeviceTest)
    val oldBook = currentBookStore.data.first()
    val oldSliderMode = lockscreenSliderModeStore.data.first()
    val oldSecondaryTextMode = lockscreenSecondaryTextModeStore.data.first()
    val audio = copyTestAudioFile()
    val bookId = BookId("headless-${UUID.randomUUID()}")
    val chapterId = ChapterId(audio.toUri())
    val chapter = Chapter(
      id = chapterId,
      name = "Headless Chapter",
      duration = 119_210L,
      fileLastModified = Instant.EPOCH,
      markData = listOf(
        MarkData(startMs = 0L, name = "Opening Section"),
        MarkData(startMs = 30_000L, name = "Second Section"),
      ),
    )
    val book = BookContent(
      id = bookId,
      playbackSpeed = 1f,
      skipSilence = false,
      isActive = true,
      lastPlayedAt = Instant.now(),
      author = "Headless Author",
      name = "Headless Book",
      addedAt = Instant.now(),
      chapters = listOf(chapterId),
      currentChapter = chapterId,
      positionInChapter = 0L,
      cover = null,
      gain = 0f,
      genre = null,
      narrator = null,
      series = null,
      part = null,
    )
    var controller: MediaController? = null
    try {
      // Let the app-start scan finish before seeding a synthetic book, or it could reconcile it out.
      scanner.scanAndAwait()
      bookContentRepo.put(book)
      chapterRepo.put(chapter)
      currentBookStore.updateData { bookId }
      lockscreenSliderModeStore.updateData { LockscreenSliderMode.CHAPTER }
      lockscreenSecondaryTextModeStore.updateData { LockscreenSecondaryTextMode.CHAPTER }

      val context = ApplicationProvider.getApplicationContext<Context>()
      val connected = withContext(Dispatchers.Main) {
        MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
          .buildAsync()
      }.let { connection -> withContext(Dispatchers.IO) { connection.get(10, TimeUnit.SECONDS) } }
      controller = connected

      playerController.play()
      awaitPlayState(PlayStateManager.PlayState.Playing)
      awaitCurrentMediaItem(connected)

      withContext(Dispatchers.Main) { connected.pause() }
      awaitPlayState(PlayStateManager.PlayState.Paused)

      withContext(Dispatchers.Main) { connected.seekTo(500L) }
      awaitPosition(bookId, 400L..600L)
      withTimeout(10_000) {
        while (
          withContext(Dispatchers.Main) {
            connected.currentPosition !in 400L..600L ||
              connected.mediaMetadata.title?.toString() != "Headless Chapter" ||
              connected.mediaMetadata.artist?.toString() != "Opening Section"
          }
        ) {
          delay(25)
        }
      }
      withContext(Dispatchers.Main) {
        (connected.currentPosition in 400L..600L) shouldBe true
        connected.mediaMetadata.title?.toString() shouldBe "Headless Chapter"
        connected.mediaMetadata.artist?.toString() shouldBe "Opening Section"
      }

      withContext(Dispatchers.Main) { connected.play() }
      awaitPlayState(PlayStateManager.PlayState.Playing)
    } finally {
      controller?.let { connected ->
        runCatching { withContext(Dispatchers.Main) { connected.pause() } }.let { }
        withContext(Dispatchers.Main) { connected.release() }
      }
      runCatching { playerController.pauseWithRewind(Duration.ZERO) }.let { }
      currentBookStore.updateData { oldBook }
      lockscreenSliderModeStore.updateData { oldSliderMode }
      lockscreenSecondaryTextModeStore.updateData { oldSecondaryTextMode }
      bookContentRepo.get(bookId)?.let { bookContentRepo.put(it.copy(isActive = false)) }
      audio.delete()
    }
  }

  private suspend fun awaitPlayState(state: PlayStateManager.PlayState) {
    withTimeout(10_000) {
      playStateManager.flow.first { it == state }
    }
  }

  private suspend fun awaitCurrentMediaItem(controller: MediaController) {
    withTimeout(10_000) {
      while (withContext(Dispatchers.Main) { controller.currentMediaItem == null }) {
        delay(25)
      }
    }
    withTimeout(10_000) {
      while (
        withContext(Dispatchers.Main) {
          controller.mediaMetadata.title?.toString() != "Headless Chapter"
        }
      ) {
        delay(25)
      }
    }
  }

  private suspend fun awaitPosition(
    bookId: BookId,
    range: LongRange,
  ) {
    withTimeout(10_000) {
      while (withContext(Dispatchers.Main) { playerController.livePlaybackState(bookId)?.positionMs?.let { it in range } != true }) {
        delay(25)
      }
    }
  }

  private fun copyTestAudioFile(): File {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val outputFile = File(context.cacheDir, "headless-${UUID.randomUUID()}.m4a")
    InstrumentationRegistry.getInstrumentation().context.assets
      .open("auphonic_chapters_demo.m4a").use { input ->
        outputFile.outputStream().use { output -> input.copyTo(output) }
      }
    return outputFile
  }
}
