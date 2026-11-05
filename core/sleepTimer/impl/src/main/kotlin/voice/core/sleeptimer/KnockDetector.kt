package voice.core.sleeptimer

interface KnockDetector {

  /**
   * Declares the microphone foreground service while the app is still visible. Android 14+ refuses to start a
   * microphone service from the background, so this has to happen when the timer is armed, not when it fires.
   * Best effort: a phone that says no simply loses the knock.
   */
  fun prepare()

  /**
   * Returns once two or three knocks were heard, or never if the microphone is not available.
   * Cancelling the caller closes the microphone immediately.
   */
  suspend fun detect()

  /** Drops the prepared service when the timer is cancelled. */
  fun release()
}
