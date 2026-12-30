package voice.core.remote

import android.content.Context
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
import voice.core.remote.artwork.Id3Artwork
import voice.core.remote.artwork.Mp4Artwork
import voice.core.remote.artwork.WebDavByteSource
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import voice.core.remote.webdav.WebDavException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.IgnorableReturnValue

/**
 * The artwork of books that are still on a server, kept in the app cache so the library shows a cover before the
 * audio is downloaded. Three places are tried: a sibling image inside the book's folder, and the embedded art
 * carried in the audio container (MP4 `covr` or ID3v2 `APIC`/`PIC`). A book with none falls back to the default figure.
 *
 * The file name carries the version of whatever supplied the image ([RemoteBook.coverVersion] for a sibling file,
 * the audio's size and timestamp for embedded art): artwork replaced on the server gets a new name, so the image
 * loader never answers with the old picture.
 */
@Inject
public class RemoteCoverCache(
  private val client: WebDavClient,
  private val sources: RemoteSourceRepo,
  private val books: RemoteBookRepo,
  private val credentials: RemoteCredentials,
  context: Context,
) {

  private val dir: File = File(context.cacheDir, "remote-covers")
  private val ensureMutex = Mutex()
  private val locksGuard = Mutex()
  private val keyLocks = mutableMapOf<String, KeyLock>()
  private val negativeLock = Any()
  private val missing = LinkedHashMap<String, Unit>(16, 0.75F, true)

  /** The cached cover of [book], or null while it is missing (never fetched, changed on the server, or evicted). */
  public fun fileFor(book: RemoteBook): File? {
    val base = book.coverBaseName() ?: return null
    return COVER_EXTENSIONS.mapNotNull { extension ->
      File(dir, base + extension).takeIf { it.isFile }
    }.firstOrNull()
  }

  /**
   * Fetches whatever is missing for every known source: the app cache can be evicted under storage pressure, and
   * books listed by an older build have no version recorded. Called when the library opens, not on each refresh.
   *
   * @param onArtwork called after each cover lands, so the cards fill in one by one instead of all at the end
   */
  public suspend fun ensureAll(onArtwork: (RemoteBook) -> Unit = {}): Unit = ensureMutex.withLock {
    coroutineScope {
      val landed = Channel<RemoteBook>(Channel.UNLIMITED)
      launch(Dispatchers.IO) {
        try {
          for (source in sources.all()) {
            currentCoroutineContext().ensureActive()
            val known = books.flow(source.id).first()
            val credential = credentials.get(source.id)
            prune(source.id, known)
            val limit = Semaphore(MAX_COVER_FETCHES_AT_ONCE)
            coroutineScope {
              known.filter { it.state != DownloadState.Downloaded }.forEach { book ->
                launch {
                  if (limit.withPermit { fetchIfMissing(source, book, credential) }) {
                    landed.send(book)
                  }
                }
              }
            }
          }
        } finally {
          landed.close()
        }
      }
      for (book in landed) onArtwork(book)
    }
  }

  /** Fetches the cover of [book] unless the cache already holds this exact version. */
  public suspend fun fetch(
    source: RemoteSource,
    book: RemoteBook,
    credentials: WebDavCredentials?,
  ) {
    fetchIfMissing(source, book, credentials)
  }

  /** [fetch], reporting whether the artwork landed now: the library redraws that card. */
  @IgnorableReturnValue
  public suspend fun fetchIfMissing(
    source: RemoteSource,
    book: RemoteBook,
    credentials: WebDavCredentials?,
  ): Boolean {
    val base = book.coverBaseName() ?: return false
    return withContext(Dispatchers.IO) {
      if (fileFor(book) != null || isKnownMissing(base)) return@withContext false
      withBookLock(base) {
        if (fileFor(book) != null || isKnownMissing(base)) return@withBookLock false
        var readFailed = false
        val onReadFailure: () -> Unit = { readFailed = true }
        val artwork = siblingImage(source, book, credentials, onReadFailure)
          ?: embeddedInAudio(source, book, credentials, onReadFailure)
        if (artwork == null) {
          if (!readFailed) rememberMissing(base)
          return@withBookLock false
        }
        writeArtwork(base, artwork, book)
      }
    }
  }

  private suspend fun writeArtwork(
    base: String,
    artwork: ByteArray,
    book: RemoteBook,
  ): Boolean {
    var part: File? = null
    return try {
      dir.mkdirs()
      currentCoroutineContext().ensureActive()
      val temp = File.createTempFile("$base-", ".part", dir).also { part = it }
      temp.writeBytes(artwork)
      currentCoroutineContext().ensureActive()
      if (!temp.renameTo(File(dir, base + artwork.extension()))) throw IOException("Can't move ${temp.name} into place")
      part = null
      true
    } catch (e: CancellationException) {
      part?.delete()
      throw e
    } catch (e: IOException) {
      part?.delete()
      Logger.w(e, "Cover of ${book.relativePath} not written")
      false
    }
  }

  /** Drops the covers of books that left the server, and the leftovers of earlier versions. */
  public suspend fun prune(
    sourceId: String,
    books: List<RemoteBook>,
  ): Unit = withContext(Dispatchers.IO) {
    val keep = books.mapNotNull { it.coverBaseName() }
    dir.listFiles()
      ?.filter { file -> file.name.startsWith(sourcePrefix(sourceId)) && keep.none { file.name.startsWith(it) } }
      ?.forEach { it.delete() }
    retainMissing(sourcePrefix(sourceId), keep.toSet())
  }

  private suspend fun <T> withBookLock(
    key: String,
    block: suspend () -> T,
  ): T {
    val entry = locksGuard.withLock {
      keyLocks.getOrPut(key) { KeyLock() }.also { it.users++ }
    }
    try {
      return entry.mutex.withLock { block() }
    } finally {
      withContext(NonCancellable) {
        locksGuard.withLock {
          entry.users--
          if (entry.users == 0) keyLocks.remove(key, entry)
        }
      }
    }
  }

  private fun isKnownMissing(base: String): Boolean = synchronized(negativeLock) { missing[base] != null }

  private fun rememberMissing(base: String) {
    synchronized(negativeLock) {
      missing[base] = Unit
      while (missing.size > MAX_NEGATIVE_ENTRIES) {
        val oldest = missing.keys.firstOrNull() ?: break
        missing.remove(oldest)
      }
    }
  }

  private fun retainMissing(
    prefix: String,
    keep: Set<String>,
  ) {
    synchronized(negativeLock) {
      val iterator = missing.keys.iterator()
      while (iterator.hasNext()) {
        val key = iterator.next()
        if (key.startsWith(prefix) && key !in keep) iterator.remove()
      }
    }
  }

  private class KeyLock {
    val mutex = Mutex()
    var users = 0
  }

  private suspend fun siblingImage(
    source: RemoteSource,
    book: RemoteBook,
    credentials: WebDavCredentials?,
    onReadFailure: () -> Unit,
  ): ByteArray? {
    val url = book.coverUrl(source) ?: return null
    return try {
      client.get(url, credentials).use { response ->
        if (response.body.contentLength() > MAX_IMAGE_BYTES) return null
        response.body.byteStream().use { it.readAtMost(MAX_IMAGE_BYTES) }
      }
    } catch (e: IOException) {
      if (e !is WebDavException || e.code != 404) onReadFailure()
      Logger.w(e, "Cover of ${book.relativePath} not fetched")
      null
    }
  }

  private suspend fun embeddedInAudio(
    source: RemoteSource,
    book: RemoteBook,
    credentials: WebDavCredentials?,
    onReadFailure: () -> Unit,
  ): ByteArray? {
    val audio = book.files.firstOrNull() ?: return null
    val byteSource = WebDavByteSource(client, book.audioUrl(source, audio), credentials, onReadFailure)
    return if (audio.name.endsWith(".mp3", ignoreCase = true)) {
      Id3Artwork(byteSource).cover() ?: Mp4Artwork(byteSource).cover()
    } else {
      Mp4Artwork(byteSource).cover() ?: Id3Artwork(byteSource).cover()
    }
  }

  private fun RemoteBook.coverBaseName(): String? {
    val version = if (coverPath != null) {
      "${coverPath.orEmpty()}\n${coverVersion.orEmpty()}"
    } else {
      // the art lives inside the audio, so the audio's identity is what tells one cover from the next
      files.firstOrNull()?.let { "${it.name}\n${it.sizeBytes}\n${it.modifiedAt ?: 0}" } ?: return null
    }
    return sourcePrefix(sourceId) + sha1("$sourceId\n$relativePath\n$version")
  }

  /** `<source id>-`: namespaced so the books of one source never prune another's covers. */
  private fun sourcePrefix(sourceId: String): String = sha1(sourceId).take(PREFIX_LENGTH) + "-"

  private fun sha1(value: String): String = MessageDigest.getInstance("SHA-1")
    .digest(value.toByteArray())
    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

  private fun ByteArray.extension(): String = when {
    startsWith(0xFF, 0xD8) -> ".jpg"
    startsWith(0x89, 0x50, 0x4E, 0x47) -> ".png"
    startsWith(0x52, 0x49, 0x46, 0x46) -> ".webp"
    // the decoder sniffs the bytes; the name only has to stay stable for the version
    else -> ".img"
  }

  private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
    size >= prefix.size && prefix.withIndex().all { (index, byte) -> this[index] == byte.toByte() }

  private fun java.io.InputStream.readAtMost(limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (total < limit) {
      val read = read(buffer, 0, minOf(buffer.size.toLong(), limit - total).toInt())
      if (read < 0) break
      out.write(buffer, 0, read)
      total += read
    }
    return out.toByteArray()
  }

  private companion object {
    const val PREFIX_LENGTH = 8
    const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    const val MAX_COVER_FETCHES_AT_ONCE = 4
    const val MAX_NEGATIVE_ENTRIES = 1024
    val COVER_EXTENSIONS = listOf(".jpg", ".png", ".webp", ".img")
  }
}

/** `<library>/<file name>` for a loose file, `<library>/<book folder>/<file name>` for a folder book. */
public fun RemoteBook.audioUrl(
  source: RemoteSource,
  file: RemoteFile,
): okhttp3.HttpUrl {
  val builder = source.libraryUrl().newBuilder()
  if (relativePath != file.name) builder.addPathSegment(relativePath)
  return builder.addPathSegment(file.name).build()
}
