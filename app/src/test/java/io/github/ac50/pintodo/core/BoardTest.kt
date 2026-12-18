package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTest {
    private val now = at("2026-12-12 10:00")

    @Test fun headlineCountsShownUndone() {
        val board = Board(todos = listOf(
            Todo(title = "a"),
            Todo(title = "b"),
            Todo(title = "gone", deletedAt = at("2026-12-12 09:00")),
            Todo(title = "finished", completedAt = at("2026-12-12 09:00")),
        ))
        assertEquals("还有 2 件待办", board.headline(now, zone))
        assertEquals("都做完了", Board().headline(now, zone))
    }

    @Test fun attentionIsTheWorstShownUndoneStatus() {
        val board = Board(todos = listOf(
            Todo(title = "later", remindAt = at("2026-12-12 11:00")),
            Todo(title = "reminding", remindAt = at("2026-12-12 09:00")),
            Todo(title = "overdue but done", dueAt = at("2026-12-12 09:30"), completedAt = at("2026-12-12 09:40")),
        ))
        assertEquals(TodoStatus.REMINDING, board.attention(now, zone))
        assertEquals(TodoStatus.NORMAL, Board().attention(now, zone))
    }

    @Test fun deletedTodosNeitherAlertNorSetAlarms() {
        val board = Board(todos = listOf(Todo(title = "gone", remindAt = at("2026-12-12 10:30"), deletedAt = at("2026-12-12 09:00"))))
        assertTrue(board.alerts(at("2026-12-12 10:00"), at("2026-12-12 11:00"), zone).isEmpty())
        assertEquals(at("2026-12-13 00:00"), board.nextAlarm(now, zone))
    }
}
