package voice.core.data.sleeptimer

import kotlinx.serialization.Serializable
import voice.core.common.serialization.LocalTimeSerializer
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@Serializable
public data class SleepTimerPreference(
  /**
   * The custom sleep time duration
   */
  val duration: Duration,
  /**
   * If the sleep timer should be automatically enabled between [autoSleepStartTime] and [autoSleepEndTime]
   */
  val autoSleepTimerEnabled: Boolean,
  @Serializable(with = LocalTimeSerializer::class)
  val autoSleepStartTime: LocalTime,
  @Serializable(with = LocalTimeSerializer::class)
  val autoSleepEndTime: LocalTime,
  /**
   * Number of chapters for "End of Chapter" mode
   */
  val chaptersCount: Int = 1,
  /**
   * If true, the running sleep timer resets when the user changes volume or resumes after pausing.
   */
  val autoResetEnabled: Boolean = true,
  /**
   * How the last stretch of a running timer is split off. The tail is the part where the listener is
   * probably asleep already: it plays, but it does not move the saved position.
   */
  val zoneMode: SleepZoneMode = SleepZoneMode.PERCENT,
  /** First share of the timer that still counts progress, in percent (PERCENT mode). */
  val zoneCountedPercent: Int = 70,
  /** Length of the tail that no longer counts progress, in minutes (TIME mode). */
  val zoneUncountedMinutes: Int = 10,
  /** How long the app keeps listening for a shake or a knock after the timer runs out, in minutes. */
  val wakeWindowMinutes: Int = 5,
  /** How much time a detected shake or knock adds. 0 means "the same as the timer was armed for". */
  val extensionMinutes: Int = 0,
  val shakeEnabled: Boolean = true,
  /** Needs RECORD_AUDIO; the microphone only opens during the wake window. */
  val knockEnabled: Boolean = false,
  /**
   * How loud a knock must be, 1 (a tap on the table counts) to 10 (a solid knock is required).
   * The detector, the settings slider and the live meter all read the RMS this maps to, so they
   * can never disagree about what counts as a knock.
   */
  val knockThresholdLevel: Int = DEFAULT_KNOCK_THRESHOLD_LEVEL,
) {

  /** Length of the tail that plays without moving the saved position. */
  public fun uncountedTail(total: Duration): Duration {
    val tail = when (zoneMode) {
      SleepZoneMode.PERCENT -> total * ((100 - zoneCountedPercent.coerceIn(0, 100)) / 100.0)
      SleepZoneMode.TIME -> zoneUncountedMinutes.minutes
    }
    return tail.coerceIn(Duration.ZERO, total)
  }

  /** The bar a frame must clear to count as a knock, in RMS of 16-bit samples. */
  public val knockThresholdRms: Double
    get() = SleepTimerPreference.knockThresholdRms(knockThresholdLevel)

  public companion object {
    public val Default: SleepTimerPreference = SleepTimerPreference(
      autoSleepTimerEnabled = false,
      autoSleepStartTime = LocalTime.of(22, 0),
      autoSleepEndTime = LocalTime.of(6, 0),
      duration = 20.minutes,
      chaptersCount = 1,
      autoResetEnabled = true,
      zoneMode = SleepZoneMode.PERCENT,
      zoneCountedPercent = 70,
      zoneUncountedMinutes = 10,
      wakeWindowMinutes = 5,
      extensionMinutes = 0,
      shakeEnabled = true,
      knockEnabled = false,
      knockThresholdLevel = DEFAULT_KNOCK_THRESHOLD_LEVEL,
    )

    /** Bounds shared by the settings UI and the timer so both clamp to the same values. */
    public const val MIN_WAKE_WINDOW_MINUTES: Int = 1
    public const val MAX_WAKE_WINDOW_MINUTES: Int = 10
    public const val MIN_EXTENSION_MINUTES: Int = 0
    public const val MAX_EXTENSION_MINUTES: Int = 60
    public const val MIN_COUNTED_PERCENT: Int = 0
    public const val MAX_COUNTED_PERCENT: Int = 100
    public const val MIN_UNCOUNTED_MINUTES: Int = 1
    public const val MAX_UNCOUNTED_MINUTES: Int = 120

    /** The whole knock threshold scale, both for the slider and for the live meter. */
    public const val MIN_KNOCK_THRESHOLD_LEVEL: Int = 1
    public const val MAX_KNOCK_THRESHOLD_LEVEL: Int = 10
    public const val DEFAULT_KNOCK_THRESHOLD_LEVEL: Int = 3

    /** RMS at both ends of the level scale: level 1 accepts a table tap, 10 wants a solid knock. */
    public const val MIN_KNOCK_THRESHOLD_RMS: Double = 200.0
    public const val MAX_KNOCK_THRESHOLD_RMS: Double = 3500.0

    /** The only place a level becomes an RMS bar; the detector and the meter both call this. */
    public fun knockThresholdRms(level: Int): Double {
      val clamped = level.coerceIn(MIN_KNOCK_THRESHOLD_LEVEL, MAX_KNOCK_THRESHOLD_LEVEL)
      val span = MAX_KNOCK_THRESHOLD_LEVEL - MIN_KNOCK_THRESHOLD_LEVEL
      val fraction = (clamped - MIN_KNOCK_THRESHOLD_LEVEL).toDouble() / span
      return MIN_KNOCK_THRESHOLD_RMS + (MAX_KNOCK_THRESHOLD_RMS - MIN_KNOCK_THRESHOLD_RMS) * fraction
    }

    /** Where the threshold mark sits in the live meter, 0..1 of its full scale. */
    public fun knockThresholdFraction(level: Int): Float {
      return (knockThresholdRms(level) / MAX_KNOCK_THRESHOLD_RMS).toFloat()
    }
  }
}

@Serializable
public enum class SleepZoneMode {
  /** The tail is a share of the timer. */
  PERCENT,

  /** The tail is a fixed number of minutes. */
  TIME,
}
