package voice.features.folderPicker.folderPicker

import androidx.core.net.toUri
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.navigation.Navigator

class FolderPickerViewModelTest {

  private val audiobookFolders = mockk<AudiobookFolders>(relaxUnitFun = true)
  private val navigator = mockk<Navigator>(relaxUnitFun = true)
  private val viewModel = FolderPickerViewModel(audiobookFolders, navigator)
  private val item = FolderPickerViewState.Item(
    name = "Books",
    id = "content://tree/primary%3ABooks".toUri(),
    folderType = FolderType.Root,
    bookCount = 3,
  )

  @Test
  fun `removing a folder asks the folders store to remove it`() {
    viewModel.removeFolder(item)

    verify(exactly = 1) { audiobookFolders.remove(item.id, FolderType.Root) }
  }

  @Test
  fun `undo re-adds the same folder grant`() {
    viewModel.restoreFolder(item)

    verify(exactly = 1) { audiobookFolders.add(item.id, FolderType.Root) }
  }
}
