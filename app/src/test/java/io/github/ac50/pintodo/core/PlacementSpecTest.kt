package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacementSpecTest {
    @Test fun placementJson() = runCases("placement.json") { c ->
        val before = specBoard(c)
        val op = c.obj("op")
        if (op.getString("type") != "place") throw AssertionError("unknown op ${op.getString("type")}")
        val after = before.place(specId(op.getString("id")), c.now, c.zone)
        assertChanged(c, before, after)
        assertEquals("order", specIds(c.obj("expect").opt("order")), after.order(c.now, c.zone).map { it.id })
    }
}
