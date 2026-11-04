package voice.core.remote.download

import android.app.NotificationChannel
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import dev.zacsweers.metro.Inject
import java.util.UUID
import voice.core.strings.R as StringsR

/** The ongoing notification a running download shows; WorkManager needs it to keep the worker alive. */
@Inject
// The manifest declares androidx.work.impl.foreground.SystemForegroundService with
// foregroundServiceType="dataSync"; the androidx.work lint rule reads only the source node.
@SuppressLint("SpecifyForegroundServiceType")
public class DownloadNotifications(private val context: Context) {

  public fun foregroundInfo(
    workId: UUID,
    title: String,
    fraction: Float?,
  ): ForegroundInfo {
    ensureChannel()
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle(context.getString(StringsR.string.remote_downloading_title, title))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .apply {
        if (fraction == null) setProgress(0, 0, true) else setProgress(100, (fraction * 100).toInt(), false)
      }
      .build()
    val id = workId.hashCode()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    } else {
      ForegroundInfo(id, notification)
    }
  }

  private fun ensureChannel() {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (manager.getNotificationChannel(CHANNEL_ID) != null) return
    manager.createNotificationChannel(
      NotificationChannel(CHANNEL_ID, context.getString(StringsR.string.remote_downloads_channel), NotificationManager.IMPORTANCE_LOW),
    )
  }

  private companion object {
    const val CHANNEL_ID = "downloads"
  }
}
