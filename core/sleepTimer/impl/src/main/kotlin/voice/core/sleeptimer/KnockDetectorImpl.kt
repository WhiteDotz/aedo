package voice.core.sleeptimer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import voice.core.logging.api.Logger

@ContributesBinding(AppScope::class)
class KnockDetectorImpl(private val context: Context) : KnockDetector {

  override fun prepare() {
    if (!hasPermission()) return
    try {
      ContextCompat.startForegroundService(context, intent(SleepWakeService.ACTION_PREPARE))
    } catch (e: Exception) {
      // Not visible, or Android 14+ refuses a microphone foreground service from the background: the knock is
      // optional, the timer is not.
      Logger.w("Could not prepare the knock listener: ${e.message}")
    }
  }

  override suspend fun detect() = coroutineScope {
    if (!hasPermission()) return@coroutineScope
    val signal = async(start = CoroutineStart.UNDISPATCHED) { SleepWakeSignals.knocks.first() }
    try {
      ContextCompat.startForegroundService(context, intent(SleepWakeService.ACTION_LISTEN))
      signal.await()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.w("Could not listen for knocks: ${e.message}")
    } finally {
      signal.cancel()
      context.stopService(intent(SleepWakeService.ACTION_LISTEN))
    }
  }

  override fun release() {
    context.stopService(intent(SleepWakeService.ACTION_PREPARE))
  }

  private fun hasPermission(): Boolean {
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED
    if (!granted) Logger.w("Knock detection is on but the microphone permission is missing")
    return granted
  }

  private fun intent(action: String): Intent = Intent(context, SleepWakeService::class.java).setAction(action)
}
