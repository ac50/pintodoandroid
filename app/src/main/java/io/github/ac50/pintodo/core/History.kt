package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Stamp {
    /** Formats [time] in [zone] with a `DateTimeFormatter` [pattern]. */
    fun format(time: Instant, pattern: String, zone: ZoneId): String =
        DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(zone).format(time)
}

object History {
    const val HEADER = "日期,事项,类型,最晚完成,完成时间"

    fun line(todo: Todo, day: String, zone: ZoneId): String = ""
}
