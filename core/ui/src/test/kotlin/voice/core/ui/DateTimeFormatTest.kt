package voice.core.ui

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class DateTimeFormatTest {

  private val spanish = Locale.forLanguageTag("es-ES")

  @Test
  fun `24-hour formatter keeps 13 30 in English and Spanish`() {
    val localTime = LocalDateTime.of(2026, 8, 2, 13, 30)

    localTimeFormatter(is24HourFormat = true, locale = Locale.US).format(localTime) shouldBe "13:30"
    localTimeFormatter(is24HourFormat = true, locale = spanish).format(localTime) shouldBe "13:30"
  }

  @Test
  fun `12-hour formatter uses AM PM in English`() {
    val midnight = LocalDateTime.of(2026, 8, 2, 0, 0)
    val afternoon = LocalDateTime.of(2026, 8, 2, 13, 30)
    val formatter = localTimeFormatter(is24HourFormat = false, locale = Locale.US)

    formatter.format(midnight) shouldBe "12:00 AM"
    formatter.format(afternoon) shouldBe "01:30 PM"
  }

  @Test
  fun `12-hour formatter in Spanish does not emit a 24-hour clock value`() {
    val afternoon = LocalDateTime.of(2026, 8, 2, 13, 30)
    val formatted = localTimeFormatter(is24HourFormat = false, locale = spanish).format(afternoon)

    formatted shouldStartWith "01:30"
    formatted shouldNotContain "13:30"
  }

  @Test
  fun `date-time formatter honors the 12-24 hour choice and locale`() {
    val dateTime = LocalDateTime.of(2026, 8, 2, 13, 30)

    val en24 = localDateTimeFormatter(is24HourFormat = true, locale = Locale.US).format(dateTime)
    en24 shouldContain "2026"
    en24 shouldContain "13:30"
    en24 shouldNotContain "PM"

    val en12 = localDateTimeFormatter(is24HourFormat = false, locale = Locale.US).format(dateTime)
    en12 shouldContain "2026"
    en12 shouldContain "01:30 PM"

    val es24 = localDateTimeFormatter(is24HourFormat = true, locale = spanish).format(dateTime)
    es24 shouldContain "2026"
    es24 shouldContain "13:30"
    es24 shouldNotContain "PM"

    val es12 = localDateTimeFormatter(is24HourFormat = false, locale = spanish).format(dateTime)
    es12 shouldContain "2026"
    es12 shouldContain "01:30"
    es12 shouldNotContain "13:30"
  }

  @Test
  fun `formatLocalTime converts the epoch millis in the requested zone`() {
    val zone = ZoneId.of("Europe/Berlin")
    val afternoon = LocalDateTime.of(2026, 8, 2, 13, 30).atZone(zone).toInstant().toEpochMilli()

    formatLocalTime(afternoon, is24HourFormat = true, locale = Locale.US, zone = zone) shouldBe "13:30"
    formatLocalTime(afternoon, is24HourFormat = false, locale = Locale.US, zone = zone) shouldBe "01:30 PM"
  }
}
