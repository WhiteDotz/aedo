package voice.core.sleeptimer

import kotlinx.coroutines.flow.Flow

interface KnockDetector {

  /**
   * Declares the microphone foreground service while the app is still visible. Android 14+ refuses to start a
   * microphone service from the background, so this has to happen when the timer is armed, not when it fires.
   * Best effort: a phone that says no simply loses the knock.
   */
  fun prepare()

  /**
   * Returns once two or three knocks were heard, or never if the microphone is not available.
   * Cancelling the caller closes the microphone immediately. The prepared service is NOT dropped
   * here: the extension a knock buys needs to listen again, and a microphone service cannot be
   * restarted from the background. Only [release] destroys it.
   */
  suspend fun detect()

  /** Drops the prepared service when the timer is cancelled or the night is over. */
  fun release()

  /**
   * Live microphone loudness, 0..1 of the knock meter scale, for calibrating the threshold in
   * settings. Cold: the microphone opens when collection starts and closes when it is cancelled.
   */
  fun meter(): Flow<Double>
}
