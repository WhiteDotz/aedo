package voice.core.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Time formatters that follow both the locale and the system 12/24-hour setting. java.time's
 * ofLocalizedTime uses the locale's preferred clock, which ignores the user's system override.
 */
fun localTimeFormatter(
  is24HourFormat: Boolean,
  locale: Locale,
): DateTimeFormatter {
  val pattern = if (is24HourFormat) "HH:mm" else "hh:mm a"
  return DateTimeFormatter.ofPattern(pattern, locale)
}

fun localDateTimeFormatter(
  is24HourFormat: Boolean,
  locale: Locale,
): DateTimeFormatter {
  return DateTimeFormatterBuilder()
    .appendLocalized(FormatStyle.MEDIUM, null)
    .appendLiteral(", ")
    .appendPattern(if (is24HourFormat) "HH:mm" else "hh:mm a")
    .toFormatter(locale)
}

fun formatLocalTime(
  epochMillis: Long,
  is24HourFormat: Boolean,
  locale: Locale,
  zone: ZoneId = ZoneId.systemDefault(),
): String {
  return localTimeFormatter(is24HourFormat, locale)
    .format(Instant.ofEpochMilli(epochMillis).atZone(zone))
}

@Composable
fun rememberLocalTimeFormatter(): DateTimeFormatter {
  val context = LocalContext.current
  val locale = LocalResources.current.configuration.locales.get(0)!!
  return remember(context, locale) {
    localTimeFormatter(is24HourFormat = DateFormat.is24HourFormat(context), locale = locale)
  }
}

@Composable
fun rememberLocalDateTimeFormatter(): DateTimeFormatter {
  val context = LocalContext.current
  val locale = LocalResources.current.configuration.locales.get(0)!!
  return remember(context, locale) {
    localDateTimeFormatter(is24HourFormat = DateFormat.is24HourFormat(context), locale = locale)
  }
}
