package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettleTest {
    /** The design's example day, 2026-12-09: two dailies and two one-offs. */
    private fun sample() = TodoList(
        "2026-12-09",
        listOf(
            Todo(title = "运动", isDaily = true, dueAt = at("2026-12-09 21:00"), completedAt = at("2026-12-09 20:41")),
            Todo(title = "喝够八杯水", isDaily = true),
            Todo(title = "回复王总邮件", dueAt = at("2026-12-09 18:00"), completedAt = at("2026-12-09 17:20")),
            Todo(title = "提交报销单"),
        ),
    )

    private val exampleRows = listOf(
        "2026-12-09,运动,每天,21:00,2026-12-09 20:41",
        "2026-12-09,喝够八杯水,每天,,",
        "2026-12-09,回复王总邮件,一次,2026-12-09 18:00,2026-12-09 17:20",
    )

    @Test fun settleSameDayDoesNothing() {
        val list = sample()
        val (settled, lines) = list.settle(at("2026-12-09 23:59"), zone)
        assertEquals(emptyList<String>(), lines)
        assertEquals(list, settled)
    }

    @Test fun settleWritesExampleRows() {
        assertEquals(exampleRows, sample().settle(at("2026-12-10 00:00"), zone).second)
    }

    @Test fun settleResetsDailiesAndDropsDoneOneOffs() {
        val (settled, _) = sample().settle(at("2026-12-10 00:00"), zone)
        assertEquals("2026-12-10", settled.day)
        assertEquals(listOf("运动", "喝够八杯水", "提交报销单"), settled.todos.map { it.title })
        assertTrue(settled.todos.none { it.isDone })
    }

    @Test fun settleBackfillsSkippedDays() {
        val (settled, lines) = sample().settle(at("2026-12-12 08:00"), zone)
        assertEquals(
            exampleRows + listOf(
                "2026-12-10,运动,每天,21:00,",
                "2026-12-10,喝够八杯水,每天,,",
                "2026-12-11,运动,每天,21:00,",
                "2026-12-11,喝够八杯水,每天,,",
            ),
            lines,
        )
        assertEquals("2026-12-12", settled.day)
    }

    @Test fun settleDoesNothingWhenDayIsInFuture() {
        val list = sample().copy(day = "2026-12-20")
        val (settled, lines) = list.settle(at("2026-12-09 10:00"), zone)
        assertEquals(emptyList<String>(), lines)
        assertEquals(list, settled)
    }

    @Test fun settleRepairsUnreadableDay() {
        val list = sample().copy(day = "坏的")
        val (settled, lines) = list.settle(at("2026-12-09 10:00"), zone)
        assertEquals(emptyList<String>(), lines)
        assertEquals("2026-12-09", settled.day)
        assertEquals(list.todos, settled.todos)
    }

    @Test fun settleReadsDayWrittenWithoutPadding() {
        val (settled, lines) = sample().copy(day = "2026-12-9").settle(at("2026-12-10 00:00"), zone)
        assertEquals(exampleRows, lines)
        assertEquals("2026-12-10", settled.day)
    }

    @Test fun lineEscapesSpecialCharacters() {
        val list = TodoList("2026-12-09", listOf(Todo(title = "a,b \"c\"\nd", isDaily = true)))
        assertEquals(listOf("2026-12-09,\"a,b \"\"c\"\"\nd\",每天,,"), list.settle(at("2026-12-10 00:00"), zone).second)
    }

    @Test fun header() {
        assertEquals("日期,事项,类型,最晚完成,完成时间", History.HEADER)
    }
}
