package voice.core.data.remote

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * A WebDAV server the listener added. The password lives outside the database (RemoteCredentials);
 * `<baseUrl>/<libraryPath>/` is the read-only library, `<baseUrl>/<syncPath>/` the sidecar root.
 */
@Entity(tableName = "remote_source")
public data class RemoteSource(
  @PrimaryKey
  val id: String,
  val label: String,
  val baseUrl: String,
  val username: String?,
  @ColumnInfo(defaultValue = "audiolibros")
  val libraryPath: String = "audiolibros",
  @ColumnInfo(defaultValue = "sync")
  val syncPath: String = "sync",
  val addedAt: Instant,
)
