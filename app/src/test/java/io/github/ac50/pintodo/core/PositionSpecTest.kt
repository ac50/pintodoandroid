package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionSpecTest {
    @Test fun positionsJson() = runCases("positions.json") { c ->
        when (val kind = c.string("kind")) {
            "between" -> {
                val key = Position.between(c.stringOrNull("a"), c.stringOrNull("b"))
                assertEquals(c.string("key"), key)
                assertTrue("valid key", Position.isValid(key))
            }
            "compareIds" -> {
                val a = Ids.parse(c.string("a")) ?: throw AssertionError("a is not an id")
                val b = Ids.parse(c.string("b")) ?: throw AssertionError("b is not an id")
                assertEquals(c.bool("less"), Ids.compare(a, b) < 0)
            }
            else -> throw AssertionError("unknown kind $kind")
        }
    }
}
