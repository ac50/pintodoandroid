package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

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

    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-00000000000$n")

    private fun todo(n: Int, position: String, completedAt: Instant? = null) = Todo(
        id = id(n), title = "T$n", createdAt = at("2026-12-10 09:00"), position = position, completedAt = completedAt,
    )

    private fun abc() = Board(listOf(todo(1, "F"), todo(2, "V"), todo(3, "k")))

    @Test fun nextStampIsNowOrOneAboveTheClock() {
        val board = Board(state = DeviceState(clock = 1797036005000))
        assertEquals(1797036005001, board.nextStamp(Instant.ofEpochSecond(1797036000)))
        assertEquals(1797036010500, board.nextStamp(Instant.ofEpochMilli(1797036010500)))
        assertEquals(1797036005000, board.state.clock)
    }

    @Test fun moveUpGoesBeforeTheUndoneAbove() {
        val before = abc()
        val after = before.moveUp(id(2), now, zone)
        assertEquals(listOf(id(2), id(1), id(3)), after.order(now, zone).map { it.id })
        val b = after.todo(id(2))!!
        assertEquals("7", b.position)
        assertEquals(1797040800000, b.stamps[TodoField.POSITION])
        assertEquals(setOf(TodoField.POSITION), b.pending)
        assertEquals(1797040800000, after.state.clock)
        assertEquals(before.todo(id(1)), after.todo(id(1)))
        assertEquals(before.todo(id(3)), after.todo(id(3)))
    }

    @Test fun moveDownGoesAfterTheUndoneBelow() {
        val after = abc().moveDown(id(1), now, zone)
        assertEquals(listOf(id(2), id(1), id(3)), after.order(now, zone).map { it.id })
        assertEquals("c", after.todo(id(1))!!.position)
    }

    @Test fun movesStopAtTheEndsAndSkipDone() {
        val board = abc()
        assertEquals(board, board.moveUp(id(1), now, zone))
        assertEquals(board, board.moveDown(id(3), now, zone))
        val withDone = Board(board.todos + todo(4, "Z", completedAt = at("2026-12-12 08:00")))
        assertEquals(withDone, withDone.moveUp(id(4), now, zone))
    }
}
