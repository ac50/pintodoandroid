package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** The day the state belongs to and the todos in the user's order. */
data class TodoList(val day: String, val todos: List<Todo> = emptyList()) {
    val undone: List<Todo> get() = emptyList()
    val done: List<Todo> get() = emptyList()
    val headline: String get() = ""

    fun add(title: String): TodoList = this
    fun toggle(id: UUID, now: Instant): TodoList = this
    fun rename(id: UUID, title: String): TodoList = this
    fun remove(id: UUID): TodoList = this
    fun update(todo: Todo): TodoList = this
    fun moveUndone(id: UUID, by: Int): TodoList = this
    fun alerts(after: Instant, upTo: Instant, zone: ZoneId): List<Todo> = emptyList()
    fun nextAlarm(now: Instant, zone: ZoneId): Instant = now
}
