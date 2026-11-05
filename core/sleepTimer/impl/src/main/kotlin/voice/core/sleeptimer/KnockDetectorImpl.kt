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

  override suspend fun detect() = coroutineScope {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
      PackageManager.PERMISSION_GRANTED
    ) {
      Logger.w("Knock detection is on but the microphone permission is missing")
      return@coroutineScope
    }
    val intent = Intent(context, SleepWakeService::class.java)
    // Subscribe BEFORE the service starts: a knock that lands in the gap between
    // startForegroundService and the first collector would otherwise be dropped.
    val signal = async(start = CoroutineStart.UNDISPATCHED) { SleepWakeSignals.knocks.first() }
    try {
      ContextCompat.startForegroundService(context, intent)
      signal.await()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // Android 14+ refuses to open the microphone from the background without a matching
      // foreground service type; a phone that denies it must lose the knock, not the timer.
      Logger.w("Could not listen for knocks: ${e.message}")
    } finally {
      signal.cancel()
      context.stopService(intent)
    }
  }
}
