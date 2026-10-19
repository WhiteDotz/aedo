package voice.core.data.remote

import kotlinx.serialization.Serializable

/** One audio file of a remote book, as the server names and sizes it. */
@Serializable
public data class RemoteFile(
  val name: String,
  val sizeBytes: Long,
  val modifiedAt: Long?,
)
