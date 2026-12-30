package voice.features.playbackScreen

import dev.zacsweers.metro.Inject
import voice.core.playback.misc.Decibel
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

@Inject
class VolumeGainFormatter {

  fun format(gain: Decibel): String = format(gain, Locale.getDefault())

  internal fun format(
    gain: Decibel,
    locale: Locale,
  ): String {
    return DecimalFormat("0.0 dB", DecimalFormatSymbols.getInstance(locale)).format(gain.value)
  }
}
