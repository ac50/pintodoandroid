package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySpecTest {
    @Test fun displayJson() = runCases("display.json") { c ->
        val board = Board(todos = specTodos(c.value("todos")))
        val expect = c.obj("expect")
        assertEquals("undone", specIds(expect.opt("undone")), board.undone(c.now, c.zone).map { it.id })
        assertEquals("done", specIds(expect.opt("done")), board.done(c.now, c.zone).map { it.id })
        val status = expect.getJSONObject("status")
        val wanted = status.keys().asSequence().associate { specId(it) to status.getString(it) }
        val actual = board.order(c.now, c.zone).associate { it.id to it.status(c.now, c.zone).name.lowercase() }
        assertEquals("status", wanted, actual)
    }

    @Test fun alertsJson() = runCases("alerts.json") { c ->
        val board = Board(todos = specTodos(c.value("todos")))
        val expect = c.obj("expect")
        assertEquals("alerts", specIds(expect.opt("alerts")), board.alerts(c.time("lastCheck"), c.now, c.zone).map { it.id })
        assertEquals("nextAlarm", specTime(expect.opt("nextAlarm")), board.nextAlarm(c.now, c.zone))
    }
}
