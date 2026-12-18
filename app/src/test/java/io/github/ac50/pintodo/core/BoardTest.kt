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

    private fun editor(n: Int) = EditorValues(abc().todo(id(n))!!)

    @Test fun finishEditingPlacesWhenImportanceRises() {
        val opened = editor(3)
        val after = abc().finishEditing(id(3), opened, opened.copy(importance = 3), false, now, zone)
        val c = after.todo(id(3))!!
        assertEquals(3, c.importance)
        assertEquals(listOf(id(3), id(1), id(2)), after.order(now, zone).map { it.id })
        assertEquals("7", c.position)
        assertEquals(setOf(TodoField.IMPORTANCE, TodoField.POSITION), c.pending)
        assertEquals(1797040800000, c.stamps[TodoField.IMPORTANCE])
        assertEquals(1797040800001, c.stamps[TodoField.POSITION])
    }

    @Test fun finishEditingWithoutARankChangeLeavesThePosition() {
        val opened = editor(2)
        val after = abc().finishEditing(id(2), opened, opened.copy(title = " B2 "), false, now, zone)
        val b = after.todo(id(2))!!
        assertEquals("B2", b.title)
        assertEquals("V", b.position)
        assertEquals(setOf(TodoField.TITLE), b.pending)
    }

    @Test fun finishEditingAfterSwitchingDailyPlaces() {
        val board = abc().let { it.copy(todos = it.todos.map { t -> if (t.id == id(3)) t.copy(importance = 3) else t }) }
        val opened = EditorValues(board.todo(id(3))!!)
        val after = board.finishEditing(id(3), opened, opened, true, now, zone)
        assertEquals(listOf(id(3), id(1), id(2)), after.order(now, zone).map { it.id })
    }

    @Test fun finishEditingOnADeletedTodoKeepsItDeleted() {
        val deletedAt = at("2026-12-12 09:00")
        val board = abc().let { it.copy(todos = it.todos.map { t -> if (t.id == id(2)) t.copy(deletedAt = deletedAt) else t }) }
        val opened = EditorValues(board.todo(id(2))!!)
        val after = board.finishEditing(id(2), opened, opened.copy(importance = 3), false, now, zone)
        val b = after.todo(id(2))!!
        assertEquals(3, b.importance)
        assertEquals(deletedAt, b.deletedAt)
        assertEquals("V", b.position)
        assertTrue(after.order(now, zone).none { it.id == id(2) })
    }

    @Test fun commitFloorsTimesToTheMinute() {
        val opened = editor(1)
        val after = abc().commit(id(1), opened, opened.copy(remindAt = at("2026-12-12 18:00:37")), now)
        assertEquals(at("2026-12-12 18:00"), after.todo(id(1))!!.remindAt)
    }

    private val tickNow = at("2026-12-12 09:00:30")

    @Test fun toggleTicksADailyDoneYesterday() {
        val board = Board(listOf(todo(1, "V", completedAt = at("2026-12-11 20:00")).copy(isDaily = true)))
        val after = board.toggle(id(1), tickNow, zone)
        assertEquals(WireTime.second(tickNow), after.todo(id(1))!!.completedAt)
        val row = after.result(RecordKey(id(1), "2026-12-12"))!!
        assertEquals(WireTime.second(tickNow), row.completedAt)
    }

    @Test fun toggleUnticksAOneOffDoneToday() {
        val done = at("2026-12-12 08:00")
        val row = DayResult(id(1), "2026-12-12", "T1", false, 2, 2, null, null, done)
        val board = Board(listOf(todo(1, "V", completedAt = done)), listOf(row))
        val after = board.toggle(id(1), tickNow, zone)
        assertEquals(null, after.todo(id(1))!!.completedAt)
        val changed = after.result(RecordKey(id(1), "2026-12-12"))!!
        assertEquals(null, changed.completedAt)
        assertTrue(ResultField.COMPLETED_AT in changed.pending)
        assertEquals(1, after.results.size)
    }

    @Test fun tickOnADeletedTodoChangesNothing() {
        val board = Board(listOf(todo(1, "V").copy(deletedAt = at("2026-12-12 08:00"))))
        assertEquals(board, board.tick(id(1), tickNow, zone))
        assertEquals(board, board.untick(id(1), tickNow, zone))
        assertEquals(board, board.toggle(id(1), tickNow, zone))
    }

    @Test fun untickOfAnEarlierDayChangesNothing() {
        val board = Board(listOf(todo(1, "V", completedAt = at("2026-12-11 20:00"))))
        assertEquals(board, board.untick(id(1), tickNow, zone))
    }

    @Test fun closeDaysOnAnEmptyBoardOnlyRecordsYesterday() {
        val closed = Board().closeDays(at("2026-12-12 09:00"), zone)
        assertTrue(closed.results.isEmpty())
        assertEquals("2026-12-11", closed.state.lastClosedDay)
        assertEquals(closed, closed.closeDays(at("2026-12-12 09:00"), zone))
    }
}
