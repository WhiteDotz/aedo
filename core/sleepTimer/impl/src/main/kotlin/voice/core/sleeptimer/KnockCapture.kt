package voice.core.sleeptimer

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Listens for two or three knocks on the nightstand.
 *
 * Raw [AudioRecord] instead of speech recognition on purpose: nothing is decoded, transcribed or
 * kept — only the loudness of 20 ms windows leaves this class, and only a boolean leaves the
 * process. The noise floor adapts so a fan or a neighbour's TV does not count, and the cluster
 * window is wide enough for a tired hand and narrow enough to reject clapping along to a podcast.
 */
internal class KnockCapture(
  private val source: Int = MediaRecorder.AudioSource.MIC,
) {

  /** @return true when a 2–3 knock pattern was heard before the caller was cancelled. */
  @SuppressLint("MissingPermission") // the caller checks RECORD_AUDIO before starting the service
  suspend fun listen(): Boolean {
    val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
    if (minBuffer <= 0) return false
    val frameBytes = FRAME_SAMPLES * 2
    val record = AudioRecord(
      source,
      SAMPLE_RATE,
      CHANNEL,
      ENCODING,
      max(minBuffer, frameBytes * 4),
    )
    if (record.state != AudioRecord.STATE_INITIALIZED) {
      record.release()
      return false
    }
    var noiseFloor = INITIAL_NOISE_FLOOR
    var knockCount = 0
    var firstKnockAtMs = 0L
    var lastKnockAtMs = 0L
    val buffer = ShortArray(FRAME_SAMPLES)
    var elapsedMs = 0L
    try {
      record.startRecording()
      while (currentCoroutineContext().isActive) {
        val read = record.read(buffer, 0, buffer.size)
        if (read <= 0) continue
        elapsedMs += FRAME_MS
        val level = rms(buffer, read)
        val threshold = max(noiseFloor * NOISE_RATIO, MIN_KNOCK_LEVEL)
        if (level < threshold) {
          // Only quiet frames teach the floor, so a run of knocks cannot raise the bar that is
          // supposed to catch them.
          noiseFloor = noiseFloor * (1 - NOISE_ADAPTATION) + level * NOISE_ADAPTATION
          if (knockCount > 0 && elapsedMs - lastKnockAtMs > CLUSTER_GAP_MS) knockCount = 0
          continue
        }
        if (elapsedMs - lastKnockAtMs < MIN_KNOCK_GAP_MS) continue
        if (knockCount == 0 || elapsedMs - firstKnockAtMs > CLUSTER_GAP_MS) {
          knockCount = 1
          firstKnockAtMs = elapsedMs
        } else {
          knockCount++
        }
        lastKnockAtMs = elapsedMs
        if (knockCount >= KNOCKS_TO_WAKE) return true
      }
    } finally {
      // stop() throws when the recorder never started; the release below still matters.
      try {
        record.stop()
      } catch (_: IllegalStateException) {
        // already stopped
      }
      record.release()
    }
    return false
  }

  private fun rms(
    buffer: ShortArray,
    length: Int,
  ): Double {
    var sum = 0.0
    for (i in 0 until length) {
      val sample = buffer[i].toDouble()
      sum += sample * sample
    }
    return sqrt(sum / length)
  }

  private companion object {
    const val SAMPLE_RATE = 16_000
    const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
    const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    const val FRAME_SAMPLES = 320 // 20 ms
    const val FRAME_MS = 20L
    const val INITIAL_NOISE_FLOOR = 120.0
    const val NOISE_RATIO = 5.0
    const val MIN_KNOCK_LEVEL = 900.0
    const val NOISE_ADAPTATION = 0.02
    const val MIN_KNOCK_GAP_MS = 120L
    const val CLUSTER_GAP_MS = 1_500L
    const val KNOCKS_TO_WAKE = 2
  }
}
