package voice.core.data.store

import androidx.datastore.core.DataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import voice.core.logging.api.Logger
import java.io.File
import java.util.Base64

/**
 * A `DataStore<Map<String, String>>` whose serialized map is encrypted with AES-GCM before it
 * reaches disk. The old plaintext file (if any) is read once, re-encrypted into the new store and
 * deleted. A lost Keystore key or a corrupt payload is handled as an empty map instead of crashing.
 */
internal class EncryptedMapDataStore(
  private val delegate: DataStore<String>,
  private val cipher: CredentialCipher,
  private val legacyFile: File,
  private val legacyJson: Json,
) : DataStore<Map<String, String>> {

  private val migrationMutex = Mutex()

  override val data: Flow<Map<String, String>> = delegate.data
    .onStart { migrateLegacyIfNeeded() }
    .map(::decode)

  override suspend fun updateData(
    transform: suspend (t: Map<String, String>) -> Map<String, String>,
  ): Map<String, String> {
    migrateLegacyIfNeeded()
    return delegate.updateData { raw ->
      encode(transform(decode(raw)))
    }.let(::decode)
  }

  private suspend fun migrateLegacyIfNeeded() {
    val legacyTmp = File("${legacyFile.path}.tmp")
    if (!legacyFile.exists() && !legacyTmp.exists()) return
    migrationMutex.withLock {
      if (legacyFile.exists()) {
        val legacy = readLegacy()
        if (legacy.isNotEmpty()) {
          delegate.updateData { current ->
            if (decode(current).isEmpty()) encode(legacy) else current
          }
        }
      }
      legacyFile.delete()
      legacyTmp.delete()
    }
  }

  private fun readLegacy(): Map<String, String> {
    return runCatching {
      val text = legacyFile.readText()
      if (text.isBlank()) emptyMap() else legacyJson.decodeFromString(LEGACY_SERIALIZER, text)
    }.getOrElse {
      // Never include the exception or file content: it held plaintext credentials.
      Logger.w("Could not read legacy remote credentials; ignoring the plaintext file")
      emptyMap()
    }
  }

  private fun decode(raw: String): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    return runCatching {
      val encrypted = Base64.getDecoder().decode(raw)
      val plaintext = cipher.decrypt(encrypted).decodeToString()
      legacyJson.decodeFromString(LEGACY_SERIALIZER, plaintext)
    }.getOrElse {
      Logger.w("Stored remote credentials could not be decrypted; treating them as empty")
      emptyMap()
    }
  }

  private fun encode(value: Map<String, String>): String {
    if (value.isEmpty()) return ""
    val plaintext = legacyJson.encodeToString(LEGACY_SERIALIZER, value).encodeToByteArray()
    return Base64.getEncoder().encodeToString(cipher.encrypt(plaintext))
  }

  private companion object {
    val LEGACY_SERIALIZER = MapSerializer(String.serializer(), String.serializer())
  }
}
