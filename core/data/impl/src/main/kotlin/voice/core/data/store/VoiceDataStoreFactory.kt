package voice.core.data.store

import android.app.Application
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import dev.zacsweers.metro.Inject
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

@Inject
internal class VoiceDataStoreFactory(
  private val json: Json,
  private val context: Application,
) {

  fun <T> create(
    serializer: KSerializer<T>,
    defaultValue: T,
    fileName: String,
    migrations: List<DataMigration<T>> = emptyList(),
    // Opt-in: a corrupted file is replaced with the default instead of poisoning every read AND
    // write of the store forever. Use for stores whose loss is acceptable (snapshots, checkpoints);
    // leave off where silent reset would itself be data loss.
    replaceCorruptedWithDefault: Boolean = false,
  ): DataStore<T> {
    return DataStoreFactory.create(
      migrations = migrations,
      corruptionHandler = if (replaceCorruptedWithDefault) {
        ReplaceFileCorruptionHandler { defaultValue }
      } else {
        null
      },
      serializer = KotlinxDataStoreSerializer(
        defaultValue = defaultValue,
        json = json,
        serializer = serializer,
      ),
    ) {
      // New stores participate in Android system backup by default. Device-specific or transient
      // stores must be added (including their .tmp file) to both backup XMLs and BackupRulesTest.
      File(context.applicationContext.filesDir, "datastore/$fileName")
    }
  }

  /**
   * A store under `noBackupFilesDir`: for secrets and device-specific state that must never travel in a
   * backup. Nothing else about it differs from [create].
   */
  fun <T> createNoBackup(
    serializer: KSerializer<T>,
    defaultValue: T,
    fileName: String,
    replaceCorruptedWithDefault: Boolean = false,
  ): DataStore<T> {
    return DataStoreFactory.create(
      corruptionHandler = if (replaceCorruptedWithDefault) {
        ReplaceFileCorruptionHandler { defaultValue }
      } else {
        null
      },
      serializer = KotlinxDataStoreSerializer(
        defaultValue = defaultValue,
        json = json,
        serializer = serializer,
      ),
    ) {
      File(context.applicationContext.noBackupFilesDir, "datastore/$fileName")
    }
  }

  /** Credentials map encrypted with AES-GCM; migrates and removes the old plaintext JSON file. */
  fun encryptedRemoteCredentials(
    cipher: CredentialCipher,
    encryptedFileName: String = ENCRYPTED_REMOTE_CREDENTIALS_FILE,
    legacyFileName: String = LEGACY_REMOTE_CREDENTIALS_FILE,
  ): DataStore<Map<String, String>> {
    val encrypted = createNoBackup(
      serializer = String.serializer(),
      defaultValue = "",
      fileName = encryptedFileName,
      replaceCorruptedWithDefault = true,
    )
    return EncryptedMapDataStore(
      delegate = encrypted,
      cipher = cipher,
      legacyFile = File(
        context.applicationContext.noBackupFilesDir,
        "datastore/$legacyFileName",
      ),
      legacyJson = json,
    )
  }

  fun int(
    fileName: String,
    defaultValue: Int,
    migrations: List<DataMigration<Int>> = emptyList(),
  ): DataStore<Int> {
    return create(
      serializer = Int.serializer(),
      defaultValue = defaultValue,
      fileName = fileName,
      migrations = migrations,
    )
  }

  fun boolean(
    fileName: String,
    defaultValue: Boolean,
    migrations: List<DataMigration<Boolean>> = emptyList(),
  ): DataStore<Boolean> {
    return create(
      serializer = Boolean.serializer(),
      defaultValue = defaultValue,
      fileName = fileName,
      migrations = migrations,
    )
  }
}

private const val ENCRYPTED_REMOTE_CREDENTIALS_FILE = "remoteCredentials.enc"
private const val LEGACY_REMOTE_CREDENTIALS_FILE = "remoteCredentials"
