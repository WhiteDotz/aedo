package voice.core.data.folders

import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.repo.internals.MemoryDataStore

@RunWith(AndroidJUnit4::class)
class AudiobookFoldersImplTest {

  private val granted = "content://com.android.externalstorage.documents/tree/primary%3ALibros".toUri()
  private val revoked = "content://com.android.externalstorage.documents/tree/primary%3AViejos".toUri()

  private val folders = AudiobookFoldersImpl(
    rootAudioBookFoldersStore = MemoryDataStore(setOf(granted, revoked)),
    singleFolderAudiobookFoldersStore = MemoryDataStore(emptySet()),
    singleFileAudiobookFoldersStore = MemoryDataStore(emptySet()),
    authorAudiobookFoldersStore = MemoryDataStore(emptySet()),
    context = ApplicationProvider.getApplicationContext(),
    cachedDocumentFileFactory = mockk(relaxed = true),
    persistedUriPermissions = object : PersistedUriPermissions {
      override fun persistedUris(): Set<Uri> = setOf(granted)
    },
    bookContentRepo = mockk(),
  )

  @Test
  fun `withoutAccess lists the configured uris whose permission is gone`() = runTest {
    folders.withoutAccess().first()[FolderType.Root].orEmpty() shouldContainExactly listOf(revoked)
  }

  @Test
  fun `all only lists the uris that still have access`() = runTest {
    folders.all().first()[FolderType.Root].orEmpty().map { it.uri } shouldBe listOf(granted)
  }
}
