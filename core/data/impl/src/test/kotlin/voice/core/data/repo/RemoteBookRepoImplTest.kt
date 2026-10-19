package voice.core.data.repo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.internals.AppDb
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class RemoteBookRepoImplTest {

  private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDb::class.java)
    .allowMainThreadQueries()
    .build()
  private val books = RemoteBookRepoImpl(db.remoteDao())
  private val sources = RemoteSourceRepoImpl(db.remoteDao())
  private val now = Instant.parse("2026-10-18T23:00:00Z")

  @After
  fun tearDown() = db.close()

  private fun book(
    path: String,
    state: DownloadState = DownloadState.NotDownloaded,
    bookId: BookId? = null,
  ) = RemoteBook(
    sourceId = "src1",
    relativePath = path,
    displayName = path,
    files = listOf(RemoteFile("$path.m4b", 10, null)),
    coverPath = null,
    state = state,
    bookId = bookId,
    seenAt = now,
  )

  @Test
  fun `replaceAll keeps the state and bookId of books already known`() = runTest {
    books.replaceAll("src1", listOf(book("A")))
    books.setState("src1", "A", DownloadState.Downloaded, BookId("file:///lib/src1/A"))

    books.replaceAll("src1", listOf(book("A"), book("B")))

    val a = books.get("src1", "A")!!
    a.state shouldBe DownloadState.Downloaded
    a.bookId shouldBe BookId("file:///lib/src1/A")
    books.get("src1", "B")!!.state shouldBe DownloadState.NotDownloaded
  }

  @Test
  fun `replaceAll drops books gone from the server unless they are downloaded`() = runTest {
    books.replaceAll("src1", listOf(book("A"), book("B")))
    books.setState("src1", "A", DownloadState.Downloaded, BookId("file:///lib/src1/A"))

    books.replaceAll("src1", emptyList())

    books.flow("src1").first().map { it.relativePath } shouldContainExactlyInAnyOrder listOf("A")
    books.get("src1", "B").shouldBeNull()
  }

  @Test
  fun `flow without a source id lists every source`() = runTest {
    books.replaceAll("src1", listOf(book("A")))
    books.replaceAll("src2", listOf(book("C").copy(sourceId = "src2")))

    books.flow().first().map { it.sourceId } shouldContainExactlyInAnyOrder listOf("src1", "src2")
  }

  @Test
  fun `sources round trip and delete`() = runTest {
    val source = RemoteSource(id = "src1", label = "hp", baseUrl = "http://h:5010/", username = "casa", addedAt = now)

    sources.put(source)
    sources.get("src1") shouldBe source
    sources.flow().first() shouldBe listOf(source)

    sources.delete("src1")
    sources.get("src1").shouldBeNull()
  }
}
