package io.github.ac50.pintodo.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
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

    private fun titlePending(todo: Todo) = todo.copy(pending = setOf(TodoField.TITLE))

    private fun pendingRow(n: Int, day: String) =
        DayResult(id(n), day, "T$n", false, 2, 2, null, null, null, pending = setOf(ResultField.COMPLETED_AT))

    @Test fun outgoingStopsAtTheLimitAndSkipsRejected() {
        val refused = titlePending(todo(0, "V")).copy(rejected = true)
        val board = Board(listOf(refused) + (1..250).map { titlePending(Todo(id = UUID(0, it.toLong()), title = "T$it")) })
        val batch = board.outgoing()
        assertEquals(200, batch.todos.size)
        assertTrue(batch.todos.none { it.id == refused.id })
        assertEquals(board.todos.subList(1, 201), batch.todos)
        assertEquals(200, batch.sent.size)
    }

    @Test fun outgoingKeepsATodoWithItsResults() {
        val t1 = titlePending(todo(1, "F"))
        val t2 = titlePending(todo(2, "V"))
        val rows = listOf(
            pendingRow(2, "2026-12-10"), pendingRow(2, "2026-12-11"), pendingRow(1, "2026-12-10"), pendingRow(1, "2026-12-11"),
        )
        val batch = Board(listOf(t1, t2), rows).outgoing(limit = 3)
        assertEquals(listOf(t1), batch.todos)
        assertEquals(rows.drop(2), batch.results)
    }

    @Test fun outgoingRemembersTheStampsSent() {
        val t = titlePending(todo(1, "V")).let { it.copy(stamps = it.stamps + (TodoField.TITLE to 7L)) }
        val stamps = mapOf(
            "title" to 7L, "isDaily" to 0L, "remindAt" to 0L, "dueAt" to 0L, "completedAt" to 0L,
            "urgency" to 0L, "importance" to 0L, "position" to 0L, "deletedAt" to 0L,
        )
        assertEquals(listOf(SentRecord(t.key, stamps)), Board(listOf(t)).outgoing().sent)
    }

    @Test fun rejectedEntriesAreReadLeniently() {
        val a = UUID.fromString("0F6B0000-0000-4000-8000-0000000000AB")
        val json = JSONObject(
            """{"epoch": "e1", "seq": 3, "more": false, "todos": [], "results": [], "clock": 0, "rejected": [
                1, {"kind": "x"}, {"kind": "todo", "id": null, "reason": "r"}, {"kind": "todo", "id": "todo-1"},
                {"kind": "result", "todoId": "${Ids.text(a).lowercase()}", "day": "2026-12-9", "reason": "r"},
                {"kind": "result", "todoId": "${Ids.text(a)}", "day": null}]}""",
        )
        assertEquals(listOf(RecordKey(a, "2026-12-9")), SyncResponse.fromWire(json).rejected)
    }

    @Test fun restartMarksEverythingPending() {
        val row = DayResult(id(1), "2026-12-11", "T1", false, 2, 2, null, null, null, rejected = true)
        val board = Board(listOf(todo(1, "V")), listOf(row), DeviceState(epoch = "e1", lastSeq = 12))
        assertEquals(1, board.rejectedCount)
        val after = board.restart(null)
        assertEquals(TodoField.entries.toSet(), after.todo(id(1))!!.pending)
        val restarted = after.result(row.key)!!
        assertEquals(ResultField.entries.toSet(), restarted.pending)
        assertFalse(restarted.rejected)
        assertEquals(0L, after.state.lastSeq)
        assertEquals(null, after.state.epoch)
        assertEquals(0, after.rejectedCount)
    }

    @Test fun restartKeepsTheNewerLocalValue() {
        val local = todo(1, "V").let { it.copy(title = "新", stamps = it.stamps + (TodoField.TITLE to 2000L)) }
        val board = Board(listOf(local), state = DeviceState(epoch = "e1", lastSeq = 12))
        // Like a restored older backup: the same todo with an older title.
        val backup = local.copy(title = "旧", stamps = local.stamps + (TodoField.TITLE to 1000L))
        val unknown = todo(2, "k")
        val response = SyncResponse("e2", 3, false, listOf(backup, unknown), emptyList(), emptyList(), clock = 2000)
        val outcome = board.applyResponse(response, emptyList(), since = 12)
        assertTrue(outcome.restart)
        assertTrue(outcome.syncAgain)
        val t = outcome.board.todo(id(1))!!
        assertEquals("新", t.title)
        assertEquals(2000L, t.stamps[TodoField.TITLE])
        assertEquals(TodoField.entries.toSet(), t.pending)
        assertEquals(unknown, outcome.board.todo(id(2)))
        assertEquals(emptySet<TodoField>(), outcome.board.todo(id(2))!!.pending)
        assertEquals(0L, outcome.board.state.lastSeq)
        assertEquals("e2", outcome.board.state.epoch)
    }

    @Test fun exportOrdersTitlesByUtf8Bytes() {
        fun row(title: String) = DayResult(
            todoId = UUID.randomUUID(), day = "2026-12-11", title = title, isDaily = true,
            urgency = 2, importance = 2, remindAt = null, dueAt = null, completedAt = null,
        )
        // U+FF21 (UTF-8 EF BC A1) sorts before U+1F600 (F0 9F 98 80); in UTF-16 the surrogate D83D sorts first.
        val board = Board(results = listOf(row("\uD83D\uDE00"), row("\uFF21")))
        val lines = board.historyCsv(at("2026-12-12 10:00"), zone).lines()
        assertEquals("2026-12-11,\uFF21,每天,中,中,,", lines[1])
        assertEquals("2026-12-11,\uD83D\uDE00,每天,中,中,,", lines[2])
    }

    // A as a daily reminding at 09:00, an editor opened on it, and then 每天必做 switched off on the record.
    private val dailyA = todo(1, "F").copy(title = "A", isDaily = true, remindAt = at("2026-12-10 09:00"), dueAt = null)
    private val dailyOpened = EditSession(dailyA)
    private val dailySwitched = Board(listOf(dailyA, todo(2, "V"), todo(3, "k"))).setDaily(id(1), false, now, zone)

    @Test fun dailySwitchCarriesUntouchedTimesIntoTheEditor() {
        val s = dailyOpened.afterDailySwitch(dailySwitched.todo(id(1))!!, now, zone)
        assertTrue(s.dailyToggled)
        assertEquals(at("2026-12-12 09:00"), s.left.remindAt)
        assertEquals(null, s.left.dueAt)
        assertEquals(dailyOpened.opened, s.opened)
        assertEquals("A", s.left.title)
    }

    @Test fun dailySwitchMovesATimeTheUserSetOntoToday() {
        // The daily picker keeps the stored date: 18:00 picked on A is 2026-12-10 18:00.
        val t = dailyOpened.copy(left = dailyOpened.left.copy(remindAt = at("2026-12-10 18:00")))
        val s = t.afterDailySwitch(dailySwitched.todo(id(1))!!, now, zone)
        assertEquals(at("2026-12-12 18:00"), s.left.remindAt)
        assertTrue(s.dailyToggled)
        val later = now.plusSeconds(60)
        val a = dailySwitched.finishEditing(id(1), s.opened, s.left, true, later, zone).todo(id(1))!!
        assertEquals(at("2026-12-12 18:00"), a.remindAt)
        assertEquals(TodoStatus.NORMAL, a.status(later, zone))
    }

    @Test fun dailySwitchKeepsATimeTurnedOff() {
        val t = dailyOpened.copy(left = dailyOpened.left.copy(remindAt = null))
        val s = t.afterDailySwitch(dailySwitched.todo(id(1))!!, now, zone)
        assertEquals(null, s.left.remindAt)
        assertTrue(s.dailyToggled)
    }

    @Test fun switchingToDailyKeepsATouchedTime() {
        val oneOff = todo(1, "F").copy(remindAt = at("2026-12-14 09:00"))
        val opened = EditSession(oneOff)
        val t = opened.copy(left = opened.left.copy(remindAt = at("2026-12-14 10:00")))
        val switched = Board(listOf(oneOff, todo(2, "V"), todo(3, "k"))).setDaily(id(1), true, now, zone)
        val s = t.afterDailySwitch(switched.todo(id(1))!!, now, zone)
        assertEquals(at("2026-12-14 10:00"), s.left.remindAt)
        assertTrue(s.dailyToggled)
    }

    @Test fun finishingAfterADailySwitchWritesNoNewTimeStamp() {
        val s = dailyOpened.afterDailySwitch(dailySwitched.todo(id(1))!!, now, zone)
        val after = dailySwitched.finishEditing(id(1), s.opened, s.left, s.dailyToggled, now.plusSeconds(60), zone)
        val a = after.todo(id(1))!!
        assertEquals(at("2026-12-12 09:00"), a.remindAt)
        // Still the switch's stamp: on commit, left equals the record, so remindAt is no change.
        assertEquals(1797040800000, a.stamps[TodoField.REMIND_AT])
        assertFalse(a.isDaily)
    }

    private fun oldHasAlert(todo: Todo, after: String, upTo: String) =
        Board(todos = listOf(todo)).alerts(at(after), at(upTo), zone).isNotEmpty()

    private fun oldNext(vararg todos: Todo) = Board(todos = todos.toList()).nextAlarm(at("2026-12-09 10:00"), zone)

    private fun oldAttention(vararg todos: Todo) = Board(todos = todos.toList()).attention(at("2026-12-09 10:00"), zone)

    @Test fun alertsWindowIsExclusiveAtLastInclusiveAtNow() {
        val todo = Todo(title = "r", remindAt = at("2026-12-09 09:00"))
        assertEquals(false, oldHasAlert(todo, "2026-12-09 08:58", "2026-12-09 08:59"))
        assertEquals(true, oldHasAlert(todo, "2026-12-09 08:59", "2026-12-09 09:00"))
        assertEquals(false, oldHasAlert(todo, "2026-12-09 09:00", "2026-12-09 09:01"))
    }

    @Test fun alertsOnDueTime() =
        assertEquals(true, oldHasAlert(Todo(title = "d", dueAt = at("2026-12-09 18:00")), "2026-12-09 17:59", "2026-12-09 18:00"))

    @Test fun alertsSkipDone() {
        val todo = Todo(title = "d", dueAt = at("2026-12-09 18:00"), completedAt = at("2026-12-09 12:00"))
        assertEquals(false, oldHasAlert(todo, "2026-12-09 17:59", "2026-12-09 18:00"))
    }

    @Test fun alertsDailyUseDayOfNow() =
        assertEquals(true, oldHasAlert(Todo(title = "r", isDaily = true, remindAt = at("2026-12-01 09:00")), "2026-12-09 08:59", "2026-12-09 09:00"))

    @Test fun nextAlarmSkipsPastNowDoneAndLaterDays() = assertEquals(at("2026-12-10 00:00"), oldNext(
        Todo(title = "past daily", isDaily = true, remindAt = at("2026-12-01 09:00")),
        Todo(title = "now", dueAt = at("2026-12-09 10:00")),
        Todo(title = "done", dueAt = at("2026-12-09 11:00"), completedAt = at("2026-12-09 09:30")),
        Todo(title = "later", dueAt = at("2026-12-12 08:00"))))

    /** In New York 2026-03-08 has 23 hours: at 02:00 EST (UTC-5) the clocks jump to 03:00 EDT (UTC-4). */
    @Test fun nextAlarmFollowsDstChange() {
        val newYork = ZoneId.of("America/New_York")
        val daily = Todo(title = "d", isDaily = true, remindAt = Instant.parse("2026-03-01T14:00:00Z")) // 09:00 EST
        val list = Board(todos = listOf(daily))
        // From 00:00 EST the daily's 09:00 is 09:00 EDT, eight hours later.
        assertEquals(Instant.parse("2026-03-08T13:00:00Z"), list.nextAlarm(Instant.parse("2026-03-08T05:00:00Z"), newYork))
        // From 10:00 EDT the next alarm is midnight EDT.
        assertEquals(Instant.parse("2026-03-09T04:00:00Z"), list.nextAlarm(Instant.parse("2026-03-08T14:00:00Z"), newYork))
    }

    @Test fun attentionIsNormalWhenNothingIsDue() {
        assertEquals(TodoStatus.NORMAL, oldAttention())
        assertEquals(TodoStatus.NORMAL, oldAttention(Todo(title = "later", remindAt = at("2026-12-09 11:00"))))
    }

    @Test fun attentionIsRemindingOnceAReminderHasPassed() = assertEquals(TodoStatus.REMINDING,
        oldAttention(Todo(title = "plain"), Todo(title = "r", remindAt = at("2026-12-09 09:00"))))

    @Test fun attentionOverdueWinsOverReminding() = assertEquals(TodoStatus.OVERDUE,
        oldAttention(Todo(title = "r", remindAt = at("2026-12-09 09:00")), Todo(title = "d", dueAt = at("2026-12-09 09:30"))))

    @Test fun attentionIgnoresDoneTodos() = assertEquals(TodoStatus.NORMAL,
        oldAttention(Todo(title = "d", dueAt = at("2026-12-09 09:30"), completedAt = at("2026-12-09 09:45"))))
}
