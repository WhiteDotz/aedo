package voice.core.sleeptimer

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import voice.core.data.sleeptimer.SleepTimerPreference
import kotlin.IgnorableReturnValue
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Listens for two or three knocks on the nightstand.
 *
 * Raw [AudioRecord] instead of speech recognition on purpose: nothing is decoded, transcribed or
 * kept — only the loudness of 20 ms windows leaves this class, and only a boolean leaves the
 * process. The pattern decision lives in [KnockPattern]; this class only owns the microphone.
 */
internal class KnockCapture(
  private val source: Int = MediaRecorder.AudioSource.MIC,
) {

  /** @return true when a 2–3 knock pattern was heard before the caller was cancelled. */
  @SuppressLint("MissingPermission") // the caller checks RECORD_AUDIO before starting the service
  suspend fun listen(minKnockLevel: Double): Boolean {
    val pattern = KnockPattern(minKnockLevel)
    var elapsedMs = 0L
    return readFrames { buffer, read ->
      elapsedMs += FRAME_MS
      pattern.onFrame(elapsedMs, rms(buffer, read))
    }
  }

  /**
   * The live meter for the threshold calibrator: emits the current loudness, 0..1 of the knock
   * meter scale, every other frame. Cold flow — collecting opens the microphone, leaving the
   * collection closes it.
   */
  fun levels(): Flow<Double> = flow {
    var framesSinceEmit = 0
    readFrames { buffer, read ->
      if (framesSinceEmit++ % 2 == 0) {
        val fraction = (rms(buffer, read) / SleepTimerPreference.MAX_KNOCK_THRESHOLD_RMS).coerceIn(0.0, 1.0)
        emit(fraction)
      }
      false
    }
  }.flowOn(Dispatchers.IO)

  /**
   * Owns one [AudioRecord] for as long as [onFrame] keeps returning false. The blocking read is
   * bounded by the frame size, so cancellation (the grace window ending, the meter screen
   * closing) lets the `finally` below release the microphone within a frame.
   *
   * @return false when the microphone could not be opened or the caller was cancelled; true as
   * soon as [onFrame] returns true.
   */
  @SuppressLint("MissingPermission") // the caller checks RECORD_AUDIO before starting
  @IgnorableReturnValue // levels() runs until the collector is cancelled; why it ended is irrelevant there
  private suspend fun readFrames(onFrame: suspend (buffer: ShortArray, read: Int) -> Boolean): Boolean {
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
    val buffer = ShortArray(FRAME_SAMPLES)
    try {
      record.startRecording()
      while (currentCoroutineContext().isActive) {
        val read = record.read(buffer, 0, buffer.size)
        if (read <= 0) continue
        if (onFrame(buffer, read)) return true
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
  }
}
