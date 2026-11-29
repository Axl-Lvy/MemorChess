package proj.memorchess.axl.core.date

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn

/** Date and time helpers over kotlinx-datetime, such as the current instant and today's date. */
object DateUtil {

  /** The current instant. */
  fun now(): Instant {
    return Clock.System.now()
  }

  /** Today's date in the system time zone. */
  fun today(): LocalDate {
    return today(TimeZone.currentSystemDefault())
  }

  /** Today's date in [timeZone]. */
  fun today(timeZone: TimeZone): LocalDate {
    return Clock.System.todayIn(timeZone)
  }

  /** This instant with its sub second part removed, in the system time zone. */
  fun Instant.truncateToSeconds(): Instant {
    val timeZone = TimeZone.currentSystemDefault()
    return this.toLocalDateTime(timeZone)
      .let { LocalDateTime(it.year, it.month.number, it.day, it.hour, it.minute, it.second) }
      .toInstant(timeZone)
  }
}
