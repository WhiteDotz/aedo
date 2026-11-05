package voice.core.sleeptimer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger
import voice.core.playback.R as PlaybackR
import voice.core.strings.R as StringsR

/**
 * Holds the microphone open for the few minutes after a sleep timer runs out, looking for the
 * knocks that mean "I am still awake". A separate foreground service and not the playback one: the
 * microphone is only open while this notice is visible, and Android 14+ requires a service with the
 * `microphone` type before a background app may record anything at all.
 */
class SleepWakeService : Service() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    createChannel()
    val notification = NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(PlaybackR.drawable.ic_notification)
      .setContentTitle(getString(StringsR.string.sleep_wake_listening_title))
      .setContentText(getString(StringsR.string.sleep_wake_listening_text))
      .setOngoing(true)
      .setSilent(true)
      .build()
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    } else {
      0
    }
    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)

    scope.launch {
      val heard = KnockCapture().listen()
      if (heard && isActive) {
        Logger.i("Knock pattern heard — handing the signal to the sleep timer")
        SleepWakeSignals.knockDetected()
      }
      stopSelf()
    }
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    scope.cancel()
    super.onDestroy()
  }

  private fun createChannel() {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(CHANNEL_ID) != null) return
    manager.createNotificationChannel(
      NotificationChannel(
        CHANNEL_ID,
        getString(StringsR.string.sleep_wake_channel),
        NotificationManager.IMPORTANCE_LOW,
      ),
    )
  }

  private companion object {
    const val CHANNEL_ID = "sleep_wake"
    const val NOTIFICATION_ID = 4711
  }
}
