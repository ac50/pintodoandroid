package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class TodoListTest {
    private val now = at("2026-12-09 10:00")

    /** [A, B✓, C, D] in the user's order. */
    private fun sample() = TodoList("2026-12-09", listOf(
        Todo(title = "A"),
        Todo(title = "B", completedAt = at("2026-12-09 08:00")),
        Todo(title = "C"),
        Todo(title = "D"),
    ))

    private fun titles(todos: List<Todo>) = todos.map { it.title }

    @Test fun addTrimsAndAppends() {
        val list = sample().add("  买菜 ")
        assertEquals(listOf("A", "B", "C", "D", "买菜"), titles(list.todos))
        assertEquals(Todo(id = list.todos.last().id, title = "买菜"), list.todos.last())
    }

    @Test fun addIgnoresBlank() = assertTrue(TodoList("2026-12-09").add("   ").todos.isEmpty())

    @Test fun toggleSetsAndClearsCompletedAt() {
        val list = sample()
        val id = list.todos[0].id
        val toggled = list.toggle(id, now)
        assertEquals(now, toggled.todos[0].completedAt)
        assertNull(toggled.toggle(id, now).todos[0].completedAt)
    }

    @Test fun renameTrimsAndIgnoresBlank() {
        val list = sample()
        val id = list.todos[0].id
        val renamed = list.rename(id, " 新 ")
        assertEquals("新", renamed.todos[0].title)
        assertEquals("新", renamed.rename(id, "  ").todos[0].title)
    }

    @Test fun remove() {
        val list = sample()
        assertEquals(listOf("A", "B", "D"), titles(list.remove(list.todos[2].id).todos))
    }

    @Test fun editChangesOnlyThatTodo() {
        val list = sample()
        val edited = list.edit(list.todos[2].id) { it.copy(isDaily = true, dueAt = at("2026-12-09 18:00")) }
        assertEquals(list.todos[2].copy(isDaily = true, dueAt = at("2026-12-09 18:00")), edited.todos[2])
        assertEquals(list.todos - list.todos[2], edited.todos - edited.todos[2])
        assertEquals(listOf("A", "B", "C", "D"), titles(edited.todos))
    }

    @Test fun editIgnoresUnknownId() {
        val list = sample()
        assertEquals(list, list.edit(UUID.randomUUID()) { it.copy(title = "x") })
    }

    @Test fun undoneAndDoneKeepUserOrder() {
        val list = sample().let { it.copy(todos = it.todos.mapIndexed { i, t -> if (i == 3) t.copy(completedAt = now) else t }) }
        assertEquals(listOf("A", "C"), titles(list.undone))
        assertEquals(listOf("B", "D"), titles(list.done))
    }

    @Test fun orderedPutsUndoneFirstKeepingUserOrder() {
        val list = sample().let { it.copy(todos = it.todos.mapIndexed { i, t -> if (i == 3) t.copy(completedAt = now) else t }) }
        assertEquals(listOf("A", "C", "B", "D"), titles(list.ordered))
    }

    @Test fun moveUndoneUpSkipsDone() =
        assertEquals(listOf("C", "B", "A", "D"), titles(sample().let { it.moveUndone(it.todos[2].id, -1) }.todos))

    @Test fun moveUndoneDownSkipsDone() =
        assertEquals(listOf("C", "B", "A", "D"), titles(sample().let { it.moveUndone(it.todos[0].id, 1) }.todos))

    @Test fun moveUndoneIgnoresEdgesAndDone() {
        val list = sample()
        assertEquals(list, list.moveUndone(list.todos[0].id, -1))
        assertEquals(list, list.moveUndone(list.todos[3].id, 1))
        assertEquals(list, list.moveUndone(list.todos[1].id, 1))
        assertEquals(list, list.moveUndone(UUID.randomUUID(), 1))
    }

    @Test fun headlineCountsUndone() {
        assertEquals("还有 3 件待办", sample().headline)
        assertEquals("都做完了", TodoList("2026-12-09").headline)
    }

    private fun hasAlert(todo: Todo, after: String, upTo: String) =
        TodoList("2026-12-09", listOf(todo)).alerts(at(after), at(upTo), zone).isNotEmpty()

    @Test fun alertWindowIsExclusiveAtLastInclusiveAtNow() {
        val todo = Todo(title = "r", remindAt = at("2026-12-09 09:00"))
        assertEquals(false, hasAlert(todo, "2026-12-09 08:58", "2026-12-09 08:59"))
        assertEquals(true, hasAlert(todo, "2026-12-09 08:59", "2026-12-09 09:00"))
        assertEquals(false, hasAlert(todo, "2026-12-09 09:00", "2026-12-09 09:01"))
    }

    @Test fun alertOnDueTime() =
        assertEquals(true, hasAlert(Todo(title = "d", dueAt = at("2026-12-09 18:00")), "2026-12-09 17:59", "2026-12-09 18:00"))

    @Test fun alertSkipsDone() {
        val todo = Todo(title = "d", dueAt = at("2026-12-09 18:00"), completedAt = at("2026-12-09 12:00"))
        assertEquals(false, hasAlert(todo, "2026-12-09 17:59", "2026-12-09 18:00"))
    }

    @Test fun alertDailyUsesDayOfNow() =
        assertEquals(true, hasAlert(Todo(title = "r", isDaily = true, remindAt = at("2026-12-01 09:00")), "2026-12-09 08:59", "2026-12-09 09:00"))

    @Test fun alertsReturnsTriggeredTodosInOrder() {
        val list = TodoList("2026-12-09", listOf(
            Todo(title = "r", remindAt = at("2026-12-09 09:00")),
            Todo(title = "x", dueAt = at("2026-12-09 12:00")),
            Todo(title = "d", dueAt = at("2026-12-09 09:01")),
        ))
        assertEquals(listOf("r", "d"), list.alerts(at("2026-12-09 08:59"), at("2026-12-09 09:01"), zone).map { it.title })
    }

    @Test fun alertsCatchUpAcrossDays() {
        val list = TodoList("2026-12-09", listOf(
            Todo(title = "once", remindAt = at("2026-12-08 09:00")),
            Todo(title = "daily", isDaily = true, remindAt = at("2026-12-01 09:00")),
        ))
        assertEquals(listOf("once", "daily"), list.alerts(at("2026-12-07 22:00"), at("2026-12-09 10:00"), zone).map { it.title })
    }

    private fun next(vararg todos: Todo) = TodoList("2026-12-09", todos.toList()).nextAlarm(at("2026-12-09 10:00"), zone)

    @Test fun nextAlarmIsMidnightWhenNothingSooner() = assertEquals(at("2026-12-10 00:00"), next())

    @Test fun nextAlarmIsEarliestUpcomingTime() = assertEquals(at("2026-12-09 18:00"),
        next(Todo(title = "a", remindAt = at("2026-12-09 09:00"), dueAt = at("2026-12-09 18:00")),
             Todo(title = "b", isDaily = true, remindAt = at("2026-12-01 20:00"))))

    @Test fun nextAlarmDailyUsesTodaysTime() = assertEquals(at("2026-12-09 12:00"),
        next(Todo(title = "d", isDaily = true, remindAt = at("2026-12-01 12:00"))))

    @Test fun nextAlarmSkipsPastNowDoneAndLaterDays() = assertEquals(at("2026-12-10 00:00"), next(
        Todo(title = "past daily", isDaily = true, remindAt = at("2026-12-01 09:00")),
        Todo(title = "now", dueAt = at("2026-12-09 10:00")),
        Todo(title = "done", dueAt = at("2026-12-09 11:00"), completedAt = at("2026-12-09 09:30")),
        Todo(title = "later", dueAt = at("2026-12-12 08:00"))))

    /** In New York 2026-03-08 has 23 hours: at 02:00 EST (UTC-5) the clocks jump to 03:00 EDT (UTC-4). */
    @Test fun nextAlarmFollowsDstChange() {
        val newYork = ZoneId.of("America/New_York")
        val daily = Todo(title = "d", isDaily = true, remindAt = Instant.parse("2026-03-01T14:00:00Z")) // 09:00 EST
        val list = TodoList("2026-03-08", listOf(daily))
        // From 00:00 EST the daily's 09:00 is 09:00 EDT, eight hours later.
        assertEquals(Instant.parse("2026-03-08T13:00:00Z"), list.nextAlarm(Instant.parse("2026-03-08T05:00:00Z"), newYork))
        // From 10:00 EDT the next alarm is midnight EDT.
        assertEquals(Instant.parse("2026-03-09T04:00:00Z"), list.nextAlarm(Instant.parse("2026-03-08T14:00:00Z"), newYork))
    }

    private fun attention(vararg todos: Todo) =
        TodoList("2026-12-09", todos.toList()).attention(at("2026-12-09 10:00"), zone)

    @Test fun attentionIsNormalWhenNothingHasComeDue() {
        assertEquals(TodoStatus.NORMAL, attention())
        assertEquals(TodoStatus.NORMAL, attention(Todo(title = "later", remindAt = at("2026-12-09 11:00"))))
    }

    @Test fun attentionIsRemindingOnceAReminderHasCome() = assertEquals(TodoStatus.REMINDING,
        attention(Todo(title = "plain"), Todo(title = "r", remindAt = at("2026-12-09 09:00"))))

    @Test fun attentionPrefersOverdue() = assertEquals(TodoStatus.OVERDUE,
        attention(Todo(title = "r", remindAt = at("2026-12-09 09:00")), Todo(title = "d", dueAt = at("2026-12-09 09:30"))))

    @Test fun attentionIgnoresDone() = assertEquals(TodoStatus.NORMAL,
        attention(Todo(title = "d", dueAt = at("2026-12-09 09:30"), completedAt = at("2026-12-09 09:45"))))
}
