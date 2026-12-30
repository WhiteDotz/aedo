package voice.core.data.sleeptimer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.store.VoiceDataStoreFactory
import java.io.File

@RunWith(AndroidJUnit4::class)
class SleepTimerPersistenceTest {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private fun chain(vararg starts: SleepTimerStart) = SleepTimerChain(starts.toList())

  private fun start(
    bookId: String = "book-1",
    chapterId: String = "chapter-1",
    positionMs: Long = 12_345L,
    atEpochMillis: Long = 1_700_000_000_000L,
    armedMinutes: Int = 30,
  ) = SleepTimerStart(
    bookId = bookId,
    chapterId = chapterId,
    positionMs = positionMs,
    atEpochMillis = atEpochMillis,
    armedMinutes = armedMinutes,
  )

  private fun stop(
    runId: Long = 7L,
    stoppedPositionMs: Long? = null,
    stoppedChapterId: String? = null,
  ) = SleepStop(
    runId = runId,
    bookId = "book-1",
    chapterId = "chapter-1",
    floorPositionMs = 10_000L,
    stoppedPositionMs = stoppedPositionMs,
    stoppedChapterId = stoppedChapterId,
    atEpochMillis = 1_700_000_100_000L,
  )

  @Test
  fun `sleep timer chain round-trips every start field`() {
    val original = chain(
      start(atEpochMillis = 1_700_000_000_000L, armedMinutes = 20),
      start(
        chapterId = "chapter-2",
        positionMs = 54_321L,
        atEpochMillis = 1_700_010_000_000L,
        armedMinutes = 0,
      ),
    )

    val encoded = json.encodeToString(SleepTimerChain.serializer(), original)
    val decoded = json.decodeFromString(SleepTimerChain.serializer(), encoded)

    decoded shouldBe original
    decoded.entries.map { it.bookId to it.chapterId } shouldBe
      listOf("book-1" to "chapter-1", "book-1" to "chapter-2")
  }

  @Test
  fun `sleep stop round-trips with null and populated optional fields`() {
    listOf(
      stop(stoppedPositionMs = null, stoppedChapterId = null),
      stop(runId = 8L, stoppedPositionMs = 99_000L, stoppedChapterId = "chapter-2"),
    ).forEach { original ->
      val encoded = json.encodeToString(SleepStop.serializer(), original)
      json.decodeFromString(SleepStop.serializer(), encoded) shouldBe original
    }
  }

  @Test
  fun `unknown fields in stored sleep timer state are ignored`() {
    val chainJson = """{"entries":[{"bookId":"b","chapterId":"c","positionMs":5,""" +
      """"atEpochMillis":10,"futureField":"ignored","armedMinutes":15}],"futureTopLevel":true}"""
    val decodedChain = json.decodeFromString(SleepTimerChain.serializer(), chainJson)
    decodedChain.entries.single().let {
      it.bookId shouldBe "b"
      it.positionMs shouldBe 5L
      it.armedMinutes shouldBe 15
    }

    val stopJson = """{"runId":3,"bookId":"b","chapterId":"c","floorPositionMs":5,""" +
      """"atEpochMillis":10,"futureField":{"nested":true}}"""
    val decodedStop = json.decodeFromString(SleepStop.serializer(), stopJson)
    decodedStop.runId shouldBe 3L
    decodedStop.stoppedPositionMs shouldBe null
    decodedStop.stoppedChapterId shouldBe null
  }

  @Test
  fun `missing optional fields in a stored sleep stop use defaults`() {
    val stopJson = """{"runId":4,"bookId":"b","chapterId":"c","floorPositionMs":10,""" +
      """"atEpochMillis":20}"""

    val decoded = json.decodeFromString(SleepStop.serializer(), stopJson)

    decoded.stoppedPositionMs shouldBe null
    decoded.stoppedChapterId shouldBe null
    decoded.floorPositionMs shouldBe 10L
  }

  @Test
  fun `sleep timer stores round-trip through the datastore factory`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val factory = VoiceDataStoreFactory(json, context)
    val stopStore = factory.create(
      serializer = SleepStop.serializer().nullable,
      defaultValue = null,
      fileName = "sleepStopPersistenceRoundtrip",
      replaceCorruptedWithDefault = true,
    )
    val chainStore = factory.create(
      serializer = SleepTimerChain.serializer(),
      defaultValue = SleepTimerChain.EMPTY,
      fileName = "sleepTimerChainPersistenceRoundtrip",
      replaceCorruptedWithDefault = true,
    )
    val expectedStop = stop(stoppedPositionMs = 42_000L, stoppedChapterId = "chapter-2")
    val expectedChain = chain(start(), start(atEpochMillis = 1_700_005_000_000L))

    stopStore.updateData { expectedStop }
    chainStore.updateData { expectedChain }

    stopStore.data.first() shouldBe expectedStop
    chainStore.data.first() shouldBe expectedChain
  }

  @Test
  fun `corrupt sleep timer files fall back to defaults and remain writable`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val factory = VoiceDataStoreFactory(json, context)
    val stopName = "sleepStopPersistenceCorrupt"
    val chainName = "sleepTimerChainPersistenceCorrupt"
    writeCorrupt(context, stopName)
    writeCorrupt(context, chainName)

    val stopStore = factory.create(
      serializer = SleepStop.serializer().nullable,
      defaultValue = null,
      fileName = stopName,
      replaceCorruptedWithDefault = true,
    )
    val chainStore = factory.create(
      serializer = SleepTimerChain.serializer(),
      defaultValue = SleepTimerChain.EMPTY,
      fileName = chainName,
      replaceCorruptedWithDefault = true,
    )

    stopStore.data.first() shouldBe null
    chainStore.data.first() shouldBe SleepTimerChain.EMPTY

    val recoveredStop = stop(runId = 9L)
    val recoveredChain = chain(start(bookId = "recovered"))
    stopStore.updateData { recoveredStop }
    chainStore.updateData { recoveredChain }
    stopStore.data.first() shouldBe recoveredStop
    chainStore.data.first() shouldBe recoveredChain
  }

  private fun writeCorrupt(
    context: Application,
    fileName: String,
  ) {
    File(context.filesDir, "datastore/$fileName").apply {
      parentFile?.mkdirs()
      writeText("{not valid json")
    }
  }
}
