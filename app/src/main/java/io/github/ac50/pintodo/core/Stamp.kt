package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Stamp {
    /** Formats [time] in [zone] with a `DateTimeFormatter` [pattern]. */
    fun format(time: Instant, pattern: String, zone: ZoneId): String =
        DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(zone).format(time)

    fun day(time: Instant, zone: ZoneId): String = format(time, "yyyy-MM-dd", zone)
}
