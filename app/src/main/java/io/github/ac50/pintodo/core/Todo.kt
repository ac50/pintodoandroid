package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

data class Todo(
    val id: UUID = UUID.randomUUID(),
    val title: String,
    val isDaily: Boolean = false,
    val remindAt: Instant? = null,
    val dueAt: Instant? = null,
    val completedAt: Instant? = null,
    // The fields of design 5.2. Their defaults are constants, so the old code and its storage round trip are unchanged.
    val createdAt: Instant = Instant.EPOCH,
    val urgency: Int = 2,
    val importance: Int = 2,
    val position: String = "V",
    val deletedAt: Instant? = null,
    val stamps: Map<TodoField, Long> = TodoField.ZERO_STAMPS, // always all nine keys
    val pending: Set<TodoField> = emptySet(), // fields changed here and not uploaded yet
    val rejected: Boolean = false, // the server refused the record
) {
    val isDone: Boolean get() = completedAt != null
}

enum class TodoStatus { NORMAL, REMINDING, OVERDUE, DONE }

/** When [time] takes effect on [day], seconds dropped; a daily todo repeats its time of day, a one-off keeps its own date. */
fun Todo.occurrence(time: Instant?, day: Instant, zone: ZoneId): Instant? {
    if (time == null) return null
    val clock = time.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
    return (if (isDaily) day else time).atZone(zone).toLocalDate().atTime(clock).atZone(zone).toInstant()
}

fun Todo.status(now: Instant, zone: ZoneId): TodoStatus = when {
    isDoneAt(now, zone) -> TodoStatus.DONE
    occurrence(dueAt, now, zone)?.let { it <= now } == true -> TodoStatus.OVERDUE
    occurrence(remindAt, now, zone)?.let { it <= now } == true -> TodoStatus.REMINDING
    else -> TodoStatus.NORMAL
}

/** Turning daily off moves the times onto the day of [now]. */
fun Todo.withDaily(daily: Boolean, now: Instant, zone: ZoneId): Todo =
    if (isDaily && !daily) copy(isDaily = false, remindAt = occurrence(remindAt, now, zone), dueAt = occurrence(dueAt, now, zone))
    else copy(isDaily = daily)

/** The time shown at the end of a row: due time, else remind time; `null` when neither is set. */
fun Todo.timeLabel(now: Instant, zone: ZoneId): String? {
    val time = occurrence(dueAt ?: remindAt, now, zone) ?: return null
    val sameDay = time.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
    return Stamp.format(time, if (sameDay) "HH:mm" else "MM-dd HH:mm", zone)
}
