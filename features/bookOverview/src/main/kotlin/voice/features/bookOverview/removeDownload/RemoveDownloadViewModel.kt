package voice.features.bookOverview.removeDownload

import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import voice.core.data.BookId
import voice.core.data.repo.RemoteBookRepo
import voice.core.remote.download.DownloadRemover
import voice.features.bookOverview.bottomSheet.BottomSheetItem
import voice.features.bookOverview.bottomSheet.BottomSheetItemViewModel
import voice.features.bookOverview.di.BookOverviewScope

/** "Remove download" for a book that came from a server: files go, progress stays (database + sidecar). */
@SingleIn(BookOverviewScope::class)
@ContributesIntoSet(BookOverviewScope::class)
@Inject
class RemoveDownloadViewModel(
  private val remoteBookRepo: RemoteBookRepo,
  private val downloadRemover: DownloadRemover,
) : BottomSheetItemViewModel {

  override suspend fun items(bookId: BookId): List<BottomSheetItem> {
    return if (remoteBookRepo.getByBookId(bookId) != null) listOf(BottomSheetItem.RemoveDownload) else emptyList()
  }

  override suspend fun onItemClick(
    bookId: BookId,
    item: BottomSheetItem,
  ) {
    if (item != BottomSheetItem.RemoveDownload) return
    val remote = remoteBookRepo.getByBookId(bookId) ?: return
    downloadRemover.remove(remote.sourceId, remote.relativePath)
  }
}
