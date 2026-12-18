package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** max(now in whole milliseconds, clock + 1) (5.5). Pure: the operation that uses it stores it as state.clock. */
internal fun Board.nextStamp(now: Instant): Long = maxOf(now.toEpochMilli(), state.clock + 1)

/** [field] gets [stamp], joins pending, and the rejected mark goes (5.9 本地改动). */
internal fun Todo.marked(field: TodoField, stamp: Long): Todo =
    copy(stamps = stamps + (field to stamp), pending = pending + field, rejected = false)

/** Whether [a] ranks before [b] (5.6 自动放置, step 1). */
internal fun ranksBefore(a: Todo, b: Todo, now: Instant, zone: ZoneId): Boolean {
    if (a.importance != b.importance) return a.importance > b.importance
    if (a.urgency != b.urgency) return a.urgency > b.urgency
    val timeA = a.occurrence(a.dueAt ?: a.remindAt, now, zone)
    val timeB = b.occurrence(b.dueAt ?: b.remindAt, now, zone)
    if (timeA != timeB) {
        if (timeA == null) return false
        if (timeB == null) return true
        return timeA < timeB
    }
    if (a.createdAt != b.createdAt) return a.createdAt < b.createdAt
    return Ids.compare(a.id, b.id) < 0
}

/** Where placement puts [todo] in [order], the full order without it (step 2): its two neighbours. */
internal fun slot(todo: Todo, order: List<Todo>, now: Instant, zone: ZoneId): Pair<Todo?, Todo?> {
    val above = order.indexOfLast { ranksBefore(it, todo, now, zone) }
    return if (above < 0) null to order.firstOrNull() else order[above] to order.getOrNull(above + 1)
}

/** Gives [id] (already in todos) a key between [before] and [after], neighbours in [order] (the full order
 *  without it), first renumbering a run of equal keys (format doc §2). Every todo whose position changes is
 *  marked with [stamp]. Leaves state.clock to the caller. */
internal fun Board.insert(id: UUID, before: Todo?, after: Todo?, order: List<Todo>, stamp: Long): Board {
    val keys = mutableMapOf<UUID, String>()
    val key: String
    if (before != null && after != null && before.position == after.position) {
        val first = order.indexOfFirst { it.id == after.id }
        var end = first
        while (end < order.size && order[end].position == after.position) end++
        val upper = order.getOrNull(end)?.position
        var previous = before.position
        for (i in first until end) {
            previous = Position.between(previous, upper)
            keys[order[i].id] = previous
        }
        key = Position.between(before.position, keys.getValue(order[first].id))
    } else {
        key = Position.between(before?.position, after?.position)
    }
    keys[id] = key
    return copy(todos = todos.map { todo -> keys[todo.id]?.let { todo.copy(position = it).marked(TodoField.POSITION, stamp) } ?: todo })
}

/** Auto-placement (5.6). Nothing changes when the todo is not shown or already sits in its slot. */
fun Board.place(id: UUID, now: Instant, zone: ZoneId): Board {
    val todo = todo(id)?.takeIf { it.isShownAt(now, zone) } ?: return this
    val (before, after) = slot(todo, order(now, zone).filter { it.id != id }, now, zone)
    return put(id, before, after, now, zone)
}

/** Puts [id] right before / after [target] in the full order; nothing when it is already there, when either is
 *  not shown, or when [target] is [id]. */
fun Board.moveBefore(id: UUID, target: UUID, now: Instant, zone: ZoneId): Board {
    val others = othersFor(id, target, now, zone) ?: return this
    val at = others.indexOfFirst { it.id == target }
    return put(id, others.getOrNull(at - 1), others[at], now, zone)
}

fun Board.moveAfter(id: UUID, target: UUID, now: Instant, zone: ZoneId): Board {
    val others = othersFor(id, target, now, zone) ?: return this
    val at = others.indexOfFirst { it.id == target }
    return put(id, others[at], others.getOrNull(at + 1), now, zone)
}

/** Android 上移 / 下移 (5.6 手动调整): before the undone todo above it, after the undone todo below it.
 *  Nothing for a done todo or at either end of the undone group. */
fun Board.moveUp(id: UUID, now: Instant, zone: ZoneId): Board {
    val undone = undone(now, zone)
    val at = undone.indexOfFirst { it.id == id }
    return if (at <= 0) this else moveBefore(id, undone[at - 1].id, now, zone)
}

fun Board.moveDown(id: UUID, now: Instant, zone: ZoneId): Board {
    val undone = undone(now, zone)
    val at = undone.indexOfFirst { it.id == id }
    return if (at < 0 || at == undone.lastIndex) this else moveAfter(id, undone[at + 1].id, now, zone)
}

/** The full order without [id], or null when [id] or [target] is not shown or they are the same todo. */
private fun Board.othersFor(id: UUID, target: UUID, now: Instant, zone: ZoneId): List<Todo>? {
    if (id == target) return null
    val full = order(now, zone)
    if (full.none { it.id == id } || full.none { it.id == target }) return null
    return full.filter { it.id != id }
}

/** Moves [id] between [before] and [after] unless it already sits there; the new stamp becomes state.clock. */
private fun Board.put(id: UUID, before: Todo?, after: Todo?, now: Instant, zone: ZoneId): Board {
    val full = order(now, zone)
    val at = full.indexOfFirst { it.id == id }
    if (full.getOrNull(at - 1)?.id == before?.id && full.getOrNull(at + 1)?.id == after?.id) return this
    val stamp = nextStamp(now)
    val moved = insert(id, before, after, full.filter { it.id != id }, stamp)
    return moved.copy(state = moved.state.copy(clock = stamp))
}
