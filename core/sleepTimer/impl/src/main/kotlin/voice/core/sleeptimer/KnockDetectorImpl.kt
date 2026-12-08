package voice.core.sleeptimer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.store.SleepTimerPreferenceStore
import voice.core.logging.api.Logger

@ContributesBinding(AppScope::class)
class KnockDetectorImpl(
  private val context: Context,
  @SleepTimerPreferenceStore
  private val sleepTimerPreferenceStore: DataStore<SleepTimerPreference>,
) : KnockDetector {

  private val capture = KnockCapture()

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
    val threshold = sleepTimerPreferenceStore.data.first().knockThresholdRms
    val signal = async(start = CoroutineStart.UNDISPATCHED) { SleepWakeSignals.knocks.first() }
    try {
      ContextCompat.startForegroundService(context, intent(SleepWakeService.ACTION_LISTEN, threshold))
      signal.await()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.w("Could not listen for knocks: ${e.message}")
    } finally {
      signal.cancel()
      // Back to prepared, NOT stopped: the extension this knock (or a shake) just bought will want
      // to listen again, and a microphone foreground service cannot come back from the background.
      // Killing it here is why the knock only ever worked once per night.
      try {
        ContextCompat.startForegroundService(context, intent(SleepWakeService.ACTION_PREPARE))
      } catch (e: Exception) {
        Logger.w("Could not park the knock listener: ${e.message}")
      }
    }
  }

  override fun release() {
    context.stopService(intent(SleepWakeService.ACTION_PREPARE))
  }

  override fun meter(): Flow<Double> {
    if (!hasPermission()) return emptyFlow()
    return capture.levels()
  }

  private fun hasPermission(): Boolean {
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED
    if (!granted) Logger.w("Knock detection is on but the microphone permission is missing")
    return granted
  }

  private fun intent(
    action: String,
    minKnockLevel: Double? = null,
  ): Intent {
    val intent = Intent(context, SleepWakeService::class.java).setAction(action)
    if (minKnockLevel != null) intent.putExtra(SleepWakeService.EXTRA_MIN_KNOCK_LEVEL, minKnockLevel)
    return intent
  }
}
