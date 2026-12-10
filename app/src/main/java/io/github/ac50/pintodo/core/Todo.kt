package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

data class Todo(
    val id: UUID = UUID.randomUUID(),
    val title: String,
    val isDaily: Boolean = false,
    val remindAt: Instant? = null,
    val dueAt: Instant? = null,
    val completedAt: Instant? = null,
) {
    val isDone: Boolean get() = completedAt != null
}

enum class TodoStatus { NORMAL, REMINDING, OVERDUE, DONE }

/** When [time] takes effect on [day], seconds dropped; a daily todo repeats its time of day, a one-off keeps its own date. */
fun Todo.occurrence(time: Instant?, day: Instant, zone: ZoneId): Instant? = time

fun Todo.status(now: Instant, zone: ZoneId): TodoStatus = TodoStatus.NORMAL

/** Turning daily off moves the times onto the day of [now]. */
fun Todo.withDaily(daily: Boolean, now: Instant, zone: ZoneId): Todo = this

/** The time shown at the end of a row: due time, else remind time; `null` when neither is set. */
fun Todo.timeLabel(now: Instant, zone: ZoneId): String? = null
