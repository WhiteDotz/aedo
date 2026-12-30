package voice.core.playback.session

import android.content.Context
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.mockk.every
import io.mockk.mockk
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ControllerTrustTest {

  private val trust = ControllerTrust(ownPackageName = "mx.whitedot.aedo") { false }

  private fun controller(packageName: String): MediaSession.ControllerInfo {
    val value = packageName
    return mockk {
      every { this@mockk.packageName } returns value
    }
  }

  @Test
  fun `rejects unknown packages`() {
    trust.isTrusted(controller("com.evil.reader"), isNotificationController = false).shouldBeFalse()
  }

  @Test
  fun `trusts our own package`() {
    trust.isTrusted(controller("mx.whitedot.aedo"), isNotificationController = false).shouldBeTrue()
  }

  @Test
  fun `trusts notification and car controllers`() {
    trust.isTrusted(controller("com.example.notification"), isNotificationController = true).shouldBeTrue()
    trust.isTrusted(controller("com.example.car"), isNotificationController = false, isCarController = true).shouldBeTrue()
  }

  @Test
  fun `trusts Android Auto and system UI packages`() {
    for (packageName in listOf(
      "com.google.android.projection.gearhead",
      "com.google.android.googlequicksearchbox",
      "com.android.systemui",
      "com.android.bluetooth",
    )) {
      trust.isTrusted(controller(packageName), isNotificationController = false).shouldBeTrue()
    }
  }

  @Test
  fun `trusts other packages signed with the same key`() {
    val sameSignature = ControllerTrust(ownPackageName = "mx.whitedot.aedo") { packageName ->
      packageName == "com.whitedot.aedo.companion"
    }

    sameSignature.isTrusted(controller("com.whitedot.aedo.companion"), isNotificationController = false).shouldBeTrue()
    sameSignature.isTrusted(controller("com.evil.reader"), isNotificationController = false).shouldBeFalse()
  }

  @Test
  fun `production trust rejects unknown and blank packages but accepts our own`() {
    val context: Context = ApplicationProvider.getApplicationContext()
    val productionTrust = ControllerTrust.create(context)

    productionTrust.isTrusted(controller("com.evil.reader"), isNotificationController = false).shouldBeFalse()
    productionTrust.isTrusted(controller(""), isNotificationController = false).shouldBeFalse()
    productionTrust.isTrusted(controller(context.packageName), isNotificationController = false).shouldBeTrue()
  }
}
