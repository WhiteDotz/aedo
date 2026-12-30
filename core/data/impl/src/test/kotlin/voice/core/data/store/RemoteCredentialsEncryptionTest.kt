package voice.core.data.store

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(AndroidJUnit4::class)
class RemoteCredentialsEncryptionTest {

  private lateinit var context: Application
  private lateinit var factory: VoiceDataStoreFactory
  private val createdFiles = mutableListOf<File>()

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext<Application>()
    factory = VoiceDataStoreFactory(Json.Default, context)
  }

  @After
  fun tearDown() {
    createdFiles.forEach { file ->
      file.delete()
      File("${file.path}.tmp").delete()
    }
  }

  private fun testKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

  private fun uniqueName(prefix: String): String = "$prefix-${UUID.randomUUID()}"

  private fun datastoreFile(name: String): File = File(context.noBackupFilesDir, "datastore/$name").also { createdFiles += it }

  @Test
  fun `passwords are encrypted on disk and round-trip through the store`() = runTest {
    val fileName = uniqueName("remoteCredentials-test")
    val legacyName = uniqueName("legacy-test")
    val key = testKey()
    val store = factory.encryptedRemoteCredentials(
      cipher = AesGcmCredentialCipher { key },
      encryptedFileName = fileName,
      legacyFileName = legacyName,
    )

    store.updateData {
      mapOf("src1.user" to "casa", "src1.pass" to "hunter2-secret")
    }

    store.data.first() shouldBe mapOf("src1.user" to "casa", "src1.pass" to "hunter2-secret")
    val raw = datastoreFile(fileName).readText()
    raw.contains("hunter2-secret").shouldBeFalse()
    raw.contains("casa").shouldBeFalse()
    datastoreFile(fileName).exists().shouldBe(true)
    File(context.filesDir, "datastore/$fileName").exists().shouldBe(false)
  }

  @Test
  fun `legacy plaintext credentials migrate once and the plaintext file is removed`() = runTest {
    val fileName = uniqueName("remoteCredentials-test")
    val legacyName = uniqueName("legacy-test")
    val legacyFile = datastoreFile(legacyName)
    legacyFile.parentFile!!.mkdirs()
    legacyFile.writeText("""{"src1.user":"casa","src1.pass":"hunter2-secret"}""")
    val legacyTmp = datastoreFile("$legacyName.tmp").apply { writeText("stale plaintext") }
    val key = testKey()

    val store = factory.encryptedRemoteCredentials(
      cipher = AesGcmCredentialCipher { key },
      encryptedFileName = fileName,
      legacyFileName = legacyName,
    )

    store.data.first() shouldBe mapOf("src1.user" to "casa", "src1.pass" to "hunter2-secret")
    legacyFile.exists().shouldBeFalse()
    legacyTmp.exists().shouldBeFalse()
    val raw = datastoreFile(fileName).readText()
    raw.contains("hunter2-secret").shouldBeFalse()
    raw.contains("casa").shouldBeFalse()
  }

  @Test
  fun `key loss yields an empty map and allows setting a new password`() = runTest {
    val fileName = uniqueName("remoteCredentials-test")
    val legacyName = uniqueName("legacy-test")
    val keyA = testKey()
    val keyB = testKey()
    val storeWithKeyA = factory.encryptedRemoteCredentials(
      cipher = AesGcmCredentialCipher { keyA },
      encryptedFileName = fileName,
      legacyFileName = legacyName,
    )
    storeWithKeyA.updateData { mapOf("src1.pass" to "hunter2-secret") }
    val encryptedRaw = datastoreFile(fileName).readText()

    val lostKeyName = uniqueName("remoteCredentials-lost-key")
    datastoreFile(lostKeyName).writeText(encryptedRaw)
    val storeWithKeyB = factory.encryptedRemoteCredentials(
      cipher = AesGcmCredentialCipher { keyB },
      encryptedFileName = lostKeyName,
      legacyFileName = uniqueName("legacy-lost-key"),
    )

    storeWithKeyB.data.first() shouldBe emptyMap()
    storeWithKeyB.updateData { it + ("src1.pass" to "new-secret") }
    storeWithKeyB.data.first() shouldBe mapOf("src1.pass" to "new-secret")
  }

  @Test
  fun `AES-GCM cipher round-trips random IVs and rejects tampering`() {
    val key = testKey()
    val cipher = AesGcmCredentialCipher { key }
    val plaintext = "password=hunter2".encodeToByteArray()

    val first = cipher.encrypt(plaintext)
    val second = cipher.encrypt(plaintext)

    first.contentEquals(second).shouldBeFalse()
    cipher.decrypt(first).decodeToString() shouldBe "password=hunter2"
    String(first, Charsets.ISO_8859_1).contains("hunter2").shouldBeFalse()
    val tampered = first.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }
    shouldThrow<GeneralSecurityException> { cipher.decrypt(tampered) }
  }

  @Test
  fun `corrupt encrypted file is handled by the DataStore corruption handler`() = runTest {
    val fileName = uniqueName("corrupt-test")
    val legacyName = uniqueName("legacy-test")
    val file = datastoreFile(fileName)
    file.parentFile!!.mkdirs()
    file.writeText("not json at all")
    val key = testKey()

    val store = factory.encryptedRemoteCredentials(
      cipher = AesGcmCredentialCipher { key },
      encryptedFileName = fileName,
      legacyFileName = legacyName,
    )

    store.data.first() shouldBe emptyMap()
  }
}
