package voice.core.remote.download

import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.RemoteBook
import java.io.File

/** A single-file book is the file itself, directly under the source folder; every other book is a folder. */
public fun RemoteBook.isSingleFile(): Boolean = files.size == 1 && files.single().name == relativePath

/** Where [book] lives once downloaded: `<root>/<source>/<relativePath>` (a folder, or the single file). */
public fun DownloadsRoot.destination(book: RemoteBook): File = File(sourceDir(book.sourceId), book.relativePath)
