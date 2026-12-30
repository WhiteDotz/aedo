package voice.core.playback.session

import android.content.Context
import android.content.pm.PackageManager
import androidx.media3.session.MediaSession

/**
 * Decides whether a media controller may connect to our session. The service is exported so Android
 * Auto, Android Automotive, the notification and system UI can control playback; an arbitrary app
 * must not be able to browse the whole library or send our custom commands (gain boost, seeks,
 * pause-with-rewind).
 */
internal class ControllerTrust(
  private val ownPackageName: String,
  private val isSameSignature: (String) -> Boolean,
) {

  fun isTrusted(
    controller: MediaSession.ControllerInfo,
    isNotificationController: Boolean,
    isCarController: Boolean = false,
  ): Boolean {
    val packageName = controller.packageName
    if (packageName == ownPackageName) return true
    if (isNotificationController || isCarController) return true
    if (packageName in TRUSTED_SYSTEM_PACKAGES) return true
    return isSameSignature(packageName)
  }

  companion object {
    private val TRUSTED_SYSTEM_PACKAGES = setOf(
      "android",
      "com.android.systemui",
      "com.google.android.projection.gearhead",
      "com.google.android.carassistant",
      "com.google.android.googlequicksearchbox",
      "com.android.car.media",
      "com.android.car.carlauncher",
      "com.android.bluetooth",
      "com.google.android.autosimulator",
      "com.google.android.wearable.app",
    )

    fun create(context: Context): ControllerTrust {
      val ownPackage = context.packageName
      return ControllerTrust(ownPackage) { otherPackage ->
        otherPackage.isNotBlank() && runCatching {
          context.packageManager.checkSignatures(otherPackage, ownPackage) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)
      }
    }
  }
}

internal fun MediaSession.isTrustedController(
  controller: MediaSession.ControllerInfo,
  trust: ControllerTrust,
): Boolean {
  val isNotification = runCatching { isMediaNotificationController(controller) }.getOrDefault(false)
  val isCar = runCatching {
    isAutoCompanionController(controller) || isAutomotiveController(controller)
  }.getOrDefault(false)
  return trust.isTrusted(
    controller = controller,
    isNotificationController = isNotification,
    isCarController = isCar,
  )
}
