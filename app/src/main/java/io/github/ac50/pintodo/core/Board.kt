package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** What belongs to this phone only (state.json, 5.10). */
data class DeviceState(
    val deviceId: String? = null,
    val epoch: String? = null,
    val lastSeq: Long = 0,
    val clock: Long = 0,
    val lastClosedDay: String? = null,
)

/** Everything the app holds: all todos (deleted ones too), all result rows, and this phone's state. */
data class Board(
    val todos: List<Todo> = emptyList(),
    val results: List<DayResult> = emptyList(),
    val state: DeviceState = DeviceState(),
) {
    fun todo(id: UUID): Todo? = todos.firstOrNull { it.id == id }

    fun result(key: RecordKey): DayResult? = results.firstOrNull { it.key == key }

    /** The full order (5.6): every shown todo, done or not, by position bytes, ties by Ids.compare. */
    fun order(now: Instant, zone: ZoneId): List<Todo> =
        todos.filter { it.isShownAt(now, zone) }
            .sortedWith { a, b -> compareUtf8(a.position, b.position).takeIf { it != 0 } ?: Ids.compare(a.id, b.id) }

    fun undone(now: Instant, zone: ZoneId): List<Todo> = order(now, zone).filter { !it.isDoneAt(now, zone) }

    fun done(now: Instant, zone: ZoneId): List<Todo> = order(now, zone).filter { it.isDoneAt(now, zone) }

    /** Shown, undone todos whose remind or due occurrence on the day of [upTo] falls in ([after], [upTo]], in display order. */
    fun alerts(after: Instant, upTo: Instant, zone: ZoneId): List<Todo> =
        undone(upTo, zone).filter { todo -> todo.moments(upTo, zone).any { it > after && it <= upTo } }

    /** The earliest remind or due occurrence later than [now] among shown, undone todos, else the coming local midnight. */
    fun nextAlarm(now: Instant, zone: ZoneId): Instant {
        val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        return (undone(now, zone).flatMap { it.moments(now, zone) }.filter { it > now } + midnight).min()
    }

    /** The most pressing status among shown, undone todos: OVERDUE, then REMINDING, else NORMAL. */
    fun attention(now: Instant, zone: ZoneId): TodoStatus =
        undone(now, zone).maxOfOrNull { it.status(now, zone) } ?: TodoStatus.NORMAL

    /** "还有 N 件待办", or "都做完了" when nothing shown is undone. */
    fun headline(now: Instant, zone: ZoneId): String =
        undone(now, zone).size.let { if (it == 0) "都做完了" else "还有 $it 件待办" }

    private fun Todo.moments(day: Instant, zone: ZoneId) =
        listOfNotNull(occurrence(remindAt, day, zone), occurrence(dueAt, day, zone))
}

/** A daily is done when completedAt falls on today's local date; a one-off whenever completedAt is set. */
fun Todo.isDoneAt(now: Instant, zone: ZoneId): Boolean {
    val completed = completedAt ?: return false
    return !isDaily || Stamp.day(completed, zone) == Stamp.day(now, zone)
}

/** Not deleted, and daily, or undone, or completed today. */
fun Todo.isShownAt(now: Instant, zone: ZoneId): Boolean =
    deletedAt == null && (isDaily || completedAt == null || Stamp.day(completedAt, zone) == Stamp.day(now, zone))
