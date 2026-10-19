package voice.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.util.UUID

@Entity(tableName = "bookmark2")
public data class Bookmark(
  val bookId: BookId,
  val chapterId: ChapterId,
  val title: String?,
  val time: Long,
  val addedAt: Instant,
  val setBySleepTimer: Boolean,
  @PrimaryKey
  val id: Id,
  /** What the listener saved: a plain note, a highlight, or a clip with an [endTime] range. */
  @ColumnInfo(defaultValue = "Note")
  val kind: Kind = Kind.Note,
  /** End of a [Kind.Clip] range in the same chapter, in ms; null for point bookmarks. */
  val endTime: Long? = null,
  /** Free text the listener attached; separate from [title] so a clip can carry both. */
  val note: String? = null,
) {

  public enum class Kind {
    Note,
    Favorite,
    Quote,
    Revisit,
    Clip,
  }

  public data class Id(val value: UUID) {
    public companion object {
      public fun random(): Id = Id(UUID.randomUUID())
    }
  }
}
