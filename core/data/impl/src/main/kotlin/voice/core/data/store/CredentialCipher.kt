package voice.core.data.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val DEFAULT_KEY_ALIAS = "aedo.remote_credentials.v1"

internal interface CredentialCipher {

  fun encrypt(plaintext: ByteArray): ByteArray

  fun decrypt(ciphertext: ByteArray): ByteArray
}

internal class AesGcmCredentialCipher(
  private val keyProvider: () -> SecretKey,
) : CredentialCipher {

  override fun encrypt(plaintext: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
    val iv = cipher.iv
    require(iv.size in 1..MAX_IV_BYTES) { "Unsupported GCM IV length" }
    val encrypted = cipher.doFinal(plaintext)
    val output = ByteArray(2 + iv.size + encrypted.size)
    output[0] = FORMAT_VERSION
    output[1] = iv.size.toByte()
    iv.copyInto(output, destinationOffset = 2)
    encrypted.copyInto(output, destinationOffset = 2 + iv.size)
    return output
  }

  override fun decrypt(ciphertext: ByteArray): ByteArray {
    require(ciphertext.size > 2 && ciphertext[0] == FORMAT_VERSION) { "Unsupported credential format" }
    val ivLength = ciphertext[1].toInt() and 0xFF
    require(ivLength in 1..MAX_IV_BYTES && ciphertext.size > 2 + ivLength) { "Invalid credential payload" }
    val iv = ciphertext.copyOfRange(2, 2 + ivLength)
    val payload = ciphertext.copyOfRange(2 + ivLength, ciphertext.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_BITS, iv))
    return cipher.doFinal(payload)
  }

  private companion object {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val TAG_BITS = 128
    const val MAX_IV_BYTES = 255
    val FORMAT_VERSION: Byte = 1
  }
}

internal class AndroidKeystoreKeyProvider(
  private val alias: String = DEFAULT_KEY_ALIAS,
) : () -> SecretKey {

  @Synchronized
  override fun invoke(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    generator.init(
      KeyGenParameterSpec.Builder(
        alias,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setRandomizedEncryptionRequired(true)
        .build(),
    )
    return generator.generateKey()
  }
}
