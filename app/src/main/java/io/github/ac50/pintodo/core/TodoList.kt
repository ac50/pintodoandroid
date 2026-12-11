package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** The day the state belongs to and the todos in the user's order. */
data class TodoList(val day: String, val todos: List<Todo> = emptyList()) {
    val undone: List<Todo> get() = todos.filter { !it.isDone }
    val done: List<Todo> get() = todos.filter { it.isDone }
    /** The order every display shows: undone todos, then done ones, each in the user's order. */
    val ordered: List<Todo> get() = undone + done
    val headline: String get() = undone.size.let { if (it == 0) "都做完了" else "还有 $it 件待办" }

    fun add(title: String): TodoList =
        title.trim().takeIf { it.isNotEmpty() }?.let { copy(todos = todos + Todo(title = it)) } ?: this

    fun toggle(id: UUID, now: Instant): TodoList =
        edit(id) { it.copy(completedAt = if (it.isDone) null else now) }

    fun rename(id: UUID, title: String): TodoList =
        title.trim().takeIf { it.isNotEmpty() }?.let { name -> edit(id) { it.copy(title = name) } } ?: this

    fun remove(id: UUID): TodoList = copy(todos = todos.filter { it.id != id })

    /** Moves an undone todo [by] places among the undone todos; done todos keep their slots. */
    fun moveUndone(id: UUID, by: Int): TodoList {
        val order = undone.toMutableList()
        val from = order.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in order.indices) return this
        order.add(to, order.removeAt(from))
        val next = order.iterator()
        return copy(todos = todos.map { if (it.isDone) it else next.next() })
    }

    /** Undone todos whose reminder or deadline fell after [after], up to and including [upTo]. */
    fun alerts(after: Instant, upTo: Instant, zone: ZoneId): List<Todo> =
        undone.filter { todo -> todo.moments(upTo, zone).any { it > after && it <= upTo } }

    /** The earliest reminder or deadline later than [now] today, else the coming midnight. */
    fun nextAlarm(now: Instant, zone: ZoneId): Instant {
        val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        return (undone.flatMap { it.moments(now, zone) }.filter { it > now } + midnight).min()
    }

    /** The most pressing status among the undone todos: overdue, then reminding, else normal. */
    fun attention(now: Instant, zone: ZoneId): TodoStatus = undone.maxOfOrNull { it.status(now, zone) } ?: TodoStatus.NORMAL

    /** Applies [change] to the current todo with this id; unchanged if there is none. */
    fun edit(id: UUID, change: (Todo) -> Todo) = copy(todos = todos.map { if (it.id == id) change(it) else it })

    private fun Todo.moments(day: Instant, zone: ZoneId) =
        listOfNotNull(occurrence(remindAt, day, zone), occurrence(dueAt, day, zone))
}

/**
 * Closes every day before the day of [now] and returns the history rows to append: one per daily todo
 * for each day, and one per one-off on the day it was completed. Dailies start each new day undone.
 */
fun TodoList.settle(now: Instant, zone: ZoneId): Pair<TodoList, List<String>> {
    val today = now.atZone(zone).toLocalDate()
    var closing = Stamp.parseDay(day) ?: return copy(day = today.toString()) to emptyList()
    if (closing >= today) return this to emptyList()
    var open = todos
    val lines = mutableListOf<String>()
    while (closing < today) {
        lines += open.filter { it.isDaily || it.isDone }.map { History.line(it, closing.toString(), zone) }
        open = open.filter { it.isDaily || !it.isDone }.map { it.copy(completedAt = null) }
        closing = closing.plusDays(1)
    }
    return TodoList(today.toString(), open) to lines
}
