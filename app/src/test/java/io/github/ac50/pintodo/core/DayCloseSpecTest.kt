package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DayCloseSpecTest {
    @Test fun daycloseJson() = runCases("dayclose.json") { c ->
        val op = c.obj("op")
        if (op.getString("type") != "closeDays") throw AssertionError("unknown op ${op.getString("type")}")
        val board = specBoard(c)
        val before = board.copy(state = board.state.copy(lastClosedDay = specStringOrNull(op.opt("lastClosedDay"))))
        val after = before.closeDays(c.now, c.zone)
        assertChanged(c, before, after)
        assertEquals("lastClosedDay", specStringOrNull(c.obj("expect").opt("lastClosedDay")), after.state.lastClosedDay)
    }
}
