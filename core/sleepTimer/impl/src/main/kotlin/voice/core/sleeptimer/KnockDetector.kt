package voice.core.sleeptimer

interface KnockDetector {

  /**
   * Returns once two or three knocks were heard, or never if the microphone is not available.
   * Cancelling the caller closes the microphone immediately.
   */
  suspend fun detect()
}
