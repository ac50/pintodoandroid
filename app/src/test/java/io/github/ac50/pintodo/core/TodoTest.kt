package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTest {
    private val todo = Todo(title = "t", remindAt = at("2026-12-09 09:00"), dueAt = at("2026-12-09 18:00"))

    @Test fun isDoneFollowsCompletedAt() {
        assertFalse(Todo(title = "a").isDone)
        assertTrue(Todo(title = "a", completedAt = at("2026-12-09 10:00")).isDone)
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

    @Test fun withDailyOffRebasesTimesToToday() {
        val daily = Todo(title = "d", isDaily = true, remindAt = at("2026-12-01 09:00"), dueAt = at("2026-12-01 18:00"))
        val once = daily.withDaily(false, at("2026-12-09 10:00"), zone)
        assertFalse(once.isDaily)
        assertEquals(at("2026-12-09 09:00"), once.remindAt)
        assertEquals(at("2026-12-09 18:00"), once.dueAt)
    }

    @Test fun withDailyOnKeepsStoredTimes() {
        val daily = todo.withDaily(true, at("2026-12-20 10:00"), zone)
        assertTrue(daily.isDaily)
        assertEquals(at("2026-12-09 09:00"), daily.remindAt)
        assertEquals(at("2026-12-09 18:00"), daily.dueAt)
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
