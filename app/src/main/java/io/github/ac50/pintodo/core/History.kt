package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Stamp {
    /** Formats [time] in [zone] with a `DateTimeFormatter` [pattern]. */
    fun format(time: Instant, pattern: String, zone: ZoneId): String =
        DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(zone).format(time)

    fun day(time: Instant, zone: ZoneId): String = format(time, "yyyy-MM-dd", zone)

    /** Reads "yyyy-MM-dd", also without zero padding; `null` if [text] is not a day. */
    fun parseDay(text: String): LocalDate? {
        val (year, month, day) = text.split("-").map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 } ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
}

/** The rows of `history.csv`: what became of a todo on one day. */
object History {
    const val HEADER = "日期,事项,类型,最晚完成,完成时间"

    /** An empty last field means the todo was not completed that day. */
    fun line(todo: Todo, day: String, zone: ZoneId): String {
        val due = todo.dueAt?.let { Stamp.format(it, if (todo.isDaily) "HH:mm" else "yyyy-MM-dd HH:mm", zone) }
        val completed = todo.completedAt?.let { Stamp.format(it, "yyyy-MM-dd HH:mm", zone) }
        return listOf(day, todo.title, if (todo.isDaily) "每天" else "一次", due.orEmpty(), completed.orEmpty())
            .joinToString(",") { escaped(it) }
    }

    private fun escaped(field: String) =
        if (field.any { it in ",\"\n\r" }) "\"" + field.replace("\"", "\"\"") + "\"" else field
}
