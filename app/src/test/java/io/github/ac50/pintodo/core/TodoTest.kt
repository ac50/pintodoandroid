package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTest {
    private val todo = Todo(title = "t", remindAt = at("2026-12-09 09:00"), dueAt = at("2026-12-09 18:00"))

    @Test fun isDoneAtOfADailyFollowsToday() {
        val daily = Todo(title = "d", isDaily = true, completedAt = at("2026-12-08 20:00"))
        assertTrue(daily.isDoneAt(at("2026-12-08 21:00"), zone))
        assertFalse(daily.isDoneAt(at("2026-12-09 10:00"), zone))
        assertTrue(daily.copy(isDaily = false).isDoneAt(at("2026-12-09 10:00"), zone))
        assertFalse(Todo(title = "a").isDoneAt(at("2026-12-09 10:00"), zone))
    }

    @Test fun statusNormalBeforeTimes() =
        assertEquals(TodoStatus.NORMAL, todo.status(at("2026-12-09 08:59"), zone))

    @Test fun statusRemindingFromRemindTime() =
        assertEquals(TodoStatus.REMINDING, todo.status(at("2026-12-09 09:00"), zone))

    @Test fun statusOverdueWinsOverReminding() =
        assertEquals(TodoStatus.OVERDUE, todo.status(at("2026-12-09 18:00"), zone))

    @Test fun statusDoneWinsOverOverdue() {
        val done = todo.copy(completedAt = at("2026-12-09 17:00"))
        assertEquals(TodoStatus.DONE, done.status(at("2026-12-09 19:00"), zone))
    }

    @Test fun dailyUsesTodaysTimeOfDay() {
        val daily = Todo(title = "d", isDaily = true, dueAt = at("2026-12-01 18:00"))
        assertEquals(TodoStatus.NORMAL, daily.status(at("2026-12-09 17:59"), zone))
        assertEquals(TodoStatus.OVERDUE, daily.status(at("2026-12-09 18:00"), zone))
    }

    @Test fun occurrenceDropsSeconds() {
        val late = Todo(title = "s", dueAt = at("2026-12-09 18:00:37"))
        assertEquals(TodoStatus.OVERDUE, late.status(at("2026-12-09 18:00"), zone))
    }

    @Test fun timeLabelPrefersDueAndAddsDateWhenNotToday() {
        val todo = Todo(title = "t", remindAt = at("2026-12-09 09:00"), dueAt = at("2026-12-09 18:00"))
        assertEquals("18:00", todo.timeLabel(at("2026-12-09 10:00"), zone))
        assertEquals("12-09 18:00", todo.timeLabel(at("2026-12-08 10:00"), zone))
        assertEquals("09:00", todo.copy(dueAt = null).timeLabel(at("2026-12-09 10:00"), zone))
        assertNull(Todo(title = "n").timeLabel(at("2026-12-09 10:00"), zone))
    }

    @Test fun dailyTimeLabelIsTodaysTime() {
        val daily = Todo(title = "d", isDaily = true, dueAt = at("2026-12-01 21:00"))
        assertEquals("21:00", daily.timeLabel(at("2026-12-09 10:00"), zone))
    }
}
