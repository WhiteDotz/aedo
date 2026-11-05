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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger
import voice.core.playback.R as PlaybackR
import voice.core.strings.R as StringsR

/**
 * Holds the microphone service for the sleep timer, in two steps.
 *
 * [ACTION_PREPARE] runs while the app is still visible — Android 14+ refuses to start a microphone foreground
 * service from the background, and by the time the timer fires the screen is off. [ACTION_LISTEN] only starts
 * reading frames once the timer runs out, so the microphone itself is open for the grace window, not all night.
 */
class SleepWakeService : Service() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var captureJob: Job? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    return when (intent?.action) {
      ACTION_LISTEN -> {
        if (!enterForeground()) return START_NOT_STICKY
        startCapture()
        START_NOT_STICKY
      }
      else -> {
        // Prepared, not listening yet: the notification says so and no frame is read.
        if (!enterForeground()) return START_NOT_STICKY
        START_NOT_STICKY
      }
    }
  }

  /** @return false when Android refuses the microphone type; the timer must survive that. */
  private fun enterForeground(): Boolean {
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
    return try {
      ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
      true
    } catch (e: SecurityException) {
      // Background, or a phone that will not grant the microphone type: the knock is lost, never the timer.
      Logger.w("Microphone foreground service refused: ${e.message}")
      stopSelf()
      false
    }
  }

  private fun startCapture() {
    if (captureJob?.isActive == true) return
    captureJob = scope.launch {
      val heard = KnockCapture().listen()
      if (heard) {
        Logger.i("Knock pattern heard — handing the signal to the sleep timer")
        SleepWakeSignals.knockDetected()
      }
      stopSelf()
    }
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

  companion object {
    const val ACTION_PREPARE = "voice.core.sleeptimer.PREPARE"
    const val ACTION_LISTEN = "voice.core.sleeptimer.LISTEN"

    private const val CHANNEL_ID = "sleep_wake"
    private const val NOTIFICATION_ID = 4711
  }
}
