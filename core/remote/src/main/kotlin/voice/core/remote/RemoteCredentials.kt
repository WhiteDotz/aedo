package voice.core.remote

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import voice.core.data.store.RemoteCredentialStore
import voice.core.remote.webdav.WebDavCredentials

/**
 * The household credential of each source, kept out of the database and backups. The backing store
 * encrypts the map with AES-GCM using a key from Android Keystore and migrates old plaintext data.
 */
@Inject
public class RemoteCredentials(
  @RemoteCredentialStore
  private val store: DataStore<Map<String, String>>,
) {

  public suspend fun get(sourceId: String): WebDavCredentials? {
    val values = store.data.first()
    val username = values["$sourceId.user"] ?: return null
    val password = values["$sourceId.pass"] ?: return null
    return WebDavCredentials(username, password)
  }

  public suspend fun set(
    sourceId: String,
    username: String,
    password: String,
  ) {
    store.updateData { it + ("$sourceId.user" to username) + ("$sourceId.pass" to password) }
  }

  public suspend fun clear(sourceId: String) {
    store.updateData { it - "$sourceId.user" - "$sourceId.pass" }
  }
}
