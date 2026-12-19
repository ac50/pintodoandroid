package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WireTimeSpecTest {
    @Test fun timesJson() = runCases("times.json") { c ->
        val parsed = WireTime.parse(c.string("text"))
        assertEquals("valid", c.bool("valid"), parsed != null)
        if (parsed != null) {
            assertEquals("seconds", c.long("epochSeconds"), parsed.epochSecond)
            assertEquals("written", c.string("canonical"), WireTime.format(parsed))
        }
    }

    @Test fun daysJson() = runCases("days.json") { c ->
        assertEquals(c.bool("valid"), WireTime.isDay(c.string("text")))
    }
}
