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
 *
 * The service survives from one grace window to the next: a knock extends the timer, and that
 * extension ends in another grace window that must listen again. Stopping here would mean
 * restarting a microphone service from the background, which Android refuses — the knock used to
 * work exactly once per night because of that. Only [KnockDetector.release] takes the service down.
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
        val threshold = intent.getDoubleExtra(
          EXTRA_MIN_KNOCK_LEVEL,
          KnockPattern.DEFAULT_MIN_KNOCK_LEVEL,
        )
        startCapture(threshold)
        START_NOT_STICKY
      }
      else -> {
        // Prepared, not listening: no frame is read. PREPARE also parks an ongoing capture, so the
        // microphone closes the moment the grace window ends while the service stays for the next one.
        if (!enterForeground()) return START_NOT_STICKY
        stopCapture()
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

  private fun startCapture(minKnockLevel: Double) {
    // Replace, never skip: a stale capture winding down after PREPARE cancelled it must not block
    // the next grace window from opening its own microphone.
    stopCapture()
    captureJob = scope.launch {
      val heard = KnockCapture().listen(minKnockLevel)
      if (heard) {
        Logger.i("Knock pattern heard — handing the signal to the sleep timer")
        SleepWakeSignals.knockDetected()
      }
      // No stopSelf() here: the extension this knock buys still needs this service in the
      // foreground. The microphone is already closed — listen() released it — and PREPARE will
      // park the rest of the service until the next grace window or release().
    }
  }

  private fun stopCapture() {
    captureJob?.cancel()
    captureJob = null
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

    /** The RMS bar from the user's threshold setting; set by [KnockDetectorImpl]. */
    const val EXTRA_MIN_KNOCK_LEVEL = "voice.core.sleeptimer.MIN_KNOCK_LEVEL"

    private const val CHANNEL_ID = "sleep_wake"
    private const val NOTIFICATION_ID = 4711
  }
}
