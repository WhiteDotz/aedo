package voice.core.data.repo.internals.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteSource

@Dao
public interface RemoteDao {

  @Query("SELECT * FROM remote_source ORDER BY addedAt")
  public fun sourcesFlow(): Flow<List<RemoteSource>>

  @Query("SELECT * FROM remote_source ORDER BY addedAt")
  public suspend fun sources(): List<RemoteSource>

  @Query("SELECT * FROM remote_source WHERE id = :id")
  public suspend fun source(id: String): RemoteSource?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putSource(source: RemoteSource)

  @Query("DELETE FROM remote_source WHERE id = :id")
  public suspend fun deleteSource(id: String)

  @Query("SELECT * FROM remote_book ORDER BY displayName")
  public fun allBooksFlow(): Flow<List<RemoteBook>>

  @Query("SELECT * FROM remote_book WHERE sourceId = :sourceId ORDER BY displayName")
  public fun booksFlow(sourceId: String): Flow<List<RemoteBook>>

  @Query("SELECT * FROM remote_book WHERE sourceId = :sourceId")
  public suspend fun books(sourceId: String): List<RemoteBook>

  @Query("SELECT * FROM remote_book WHERE sourceId = :sourceId AND relativePath = :relativePath")
  public suspend fun book(
    sourceId: String,
    relativePath: String,
  ): RemoteBook?

  @Query("SELECT * FROM remote_book WHERE bookId = :bookId LIMIT 1")
  public suspend fun bookByBookId(bookId: BookId): RemoteBook?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putBooks(books: List<RemoteBook>)

  @Query("DELETE FROM remote_book WHERE sourceId = :sourceId AND relativePath IN (:relativePaths)")
  public suspend fun deleteBooks(
    sourceId: String,
    relativePaths: List<String>,
  )

  @Query("DELETE FROM remote_book WHERE sourceId = :sourceId")
  public suspend fun deleteAllBooks(sourceId: String)

  @Query("UPDATE remote_book SET state = :state, bookId = :bookId WHERE sourceId = :sourceId AND relativePath = :relativePath")
  public suspend fun setState(
    sourceId: String,
    relativePath: String,
    state: DownloadState,
    bookId: BookId?,
  )
}
