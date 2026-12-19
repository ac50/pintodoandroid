package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** completedAt = now, and the (todo, local day of now) row written whole as a snapshot; one stamp for all.
 *  Nothing for a missing or deleted todo. */
fun Board.tick(id: UUID, now: Instant, zone: ZoneId): Board {
    val todo = todo(id)?.takeIf { it.deletedAt == null } ?: return this
    val stamp = nextStamp(now)
    val completedAt = WireTime.second(now)
    val ticked = todo.copy(completedAt = completedAt).marked(TodoField.COMPLETED_AT, stamp)
    val row = snapshot(ticked, Stamp.day(now, zone), completedAt, stamp, zone)
    return store(ticked, row, stamp)
}

/** Only when completedAt falls on today: completedAt = null; today's row gets completedAt null (only that
 *  field stamped), or, with no row for today, a new snapshot row with completedAt null. Otherwise nothing. */
fun Board.untick(id: UUID, now: Instant, zone: ZoneId): Board {
    val todo = todo(id)?.takeIf { it.deletedAt == null } ?: return this
    val day = Stamp.day(now, zone)
    if (todo.completedAt?.let { Stamp.day(it, zone) } != day) return this
    val stamp = nextStamp(now)
    val unticked = todo.copy(completedAt = null).marked(TodoField.COMPLETED_AT, stamp)
    val existing = result(RecordKey(id, day))
    val row = if (existing == null) {
        snapshot(unticked, day, null, stamp, zone)
    } else {
        existing.copy(
            completedAt = null,
            stamps = existing.stamps + (ResultField.COMPLETED_AT to stamp),
            pending = existing.pending + ResultField.COMPLETED_AT,
            rejected = false,
        )
    }
    return store(unticked, row, stamp)
}

/** What the round button does: untick when isDoneAt(now, zone), otherwise tick. */
fun Board.toggle(id: UUID, now: Instant, zone: ZoneId): Board {
    val todo = todo(id) ?: return this
    return if (todo.isDoneAt(now, zone)) untick(id, now, zone) else tick(id, now, zone)
}

/** The row for ([todo], [day]) as the todo is now, remindAt and dueAt as they take effect on [day];
 *  all seven stamps [stamp], all seven fields pending, not rejected. Task 8 reuses it with stamp 0. */
internal fun snapshot(todo: Todo, day: String, completedAt: Instant?, stamp: Long, zone: ZoneId): DayResult {
    val start = WireTime.startOfDay(day, zone)
    return DayResult(
        todoId = todo.id, day = day, title = todo.title, isDaily = todo.isDaily,
        urgency = todo.urgency, importance = todo.importance,
        remindAt = todo.occurrence(todo.remindAt, start, zone), dueAt = todo.occurrence(todo.dueAt, start, zone),
        completedAt = completedAt,
        stamps = ResultField.entries.associateWith { stamp }, pending = ResultField.entries.toSet(), rejected = false,
    )
}

/** Replaces the todo, and the one row for its (todo, day) or adds it; state.clock = [stamp]. */
private fun Board.store(todo: Todo, row: DayResult, stamp: Long): Board = copy(
    todos = todos.map { if (it.id == todo.id) todo else it },
    results = if (results.any { it.key == row.key }) results.map { if (it.key == row.key) row else it } else results + row,
    state = state.copy(clock = stamp),
)
