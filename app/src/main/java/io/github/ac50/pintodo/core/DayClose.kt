package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId

/** 5.7 day close: closes every day after state.lastClosedDay up to yesterday, then lastClosedDay = yesterday.
 *  Never makes a stamp; the clock does not move. */
fun Board.closeDays(now: Instant, zone: ZoneId): Board {
    val yesterday = WireTime.plusDays(Stamp.day(now, zone), -1)
    val last = state.lastClosedDay?.takeIf { WireTime.isDay(it) }
    if (last == null) return copy(state = state.copy(lastClosedDay = yesterday))
    if (last >= yesterday) return this

    val known = results.mapTo(HashSet()) { it.key }
    val added = ArrayList<DayResult>()
    var day = WireTime.plusDays(last, 1)
    while (day <= yesterday) {
        val next = WireTime.startOfDay(WireTime.plusDays(day, 1), zone)
        for (todo in todos) {
            if (todo.createdAt >= next) continue
            if (todo.deletedAt?.let { it < next } == true) continue
            if (!todo.isDaily || !Instant.ofEpochMilli(todo.stamps.getValue(TodoField.IS_DAILY)).isBefore(next)) continue
            val key = RecordKey(todo.id, day)
            if (!known.add(key)) continue
            added += missedRow(todo, day, zone)
        }
        day = WireTime.plusDays(day, 1)
    }
    return copy(results = results + added, state = state.copy(lastClosedDay = yesterday))
}

/** A row for a day nobody wrote one: all stamps 0, all fields pending; a completion on that very day is kept. */
private fun missedRow(todo: Todo, day: String, zone: ZoneId): DayResult {
    val row = snapshot(todo, day, null, 0, zone)
    val completed = todo.completedAt?.takeIf { Stamp.day(it, zone) == day } ?: return row
    return row.copy(
        completedAt = completed,
        stamps = row.stamps + (ResultField.COMPLETED_AT to todo.stamps.getValue(TodoField.COMPLETED_AT)),
    )
}
