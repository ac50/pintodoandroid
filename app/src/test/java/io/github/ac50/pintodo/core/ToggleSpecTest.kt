package io.github.ac50.pintodo.core

import org.junit.Test

class ToggleSpecTest {
    @Test fun toggleJson() = runCases("toggle.json") { c ->
        val before = specBoard(c)
        val op = c.obj("op")
        val id = specId(op.getString("id"))
        val after = when (val type = op.getString("type")) {
            "tick" -> before.tick(id, c.now, c.zone)
            "untick" -> before.untick(id, c.now, c.zone)
            else -> throw AssertionError("unknown op $type")
        }
        assertChanged(c, before, after)
    }
}
