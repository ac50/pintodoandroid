package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class WireTimeTest {
    @Test fun offsetHoursGoUpTo23() {
        assertEquals(1796992927L, WireTime.parse("2026-12-12T12:41:07+23:59")!!.epochSecond)
        assertNull(WireTime.parse("2026-12-12T12:41:07+24:00"))
        assertNull(WireTime.parse("2026-12-12T12:41:07+08:60"))
        assertNull(WireTime.parse("2026-12-12T12:41:07+08:00:00"))
    }

    @Test fun onlyAsciiDigits() {
        assertNull(WireTime.parse("２０２６-12-12T12:41:07Z"))
        assertFalse(WireTime.isDay("２０２６-12-12"))
    }

    @Test fun formatDropsTheFraction() {
        assertEquals("2026-12-12T12:41:07Z", WireTime.format(Instant.ofEpochMilli(1797079267750)))
    }

    @Test fun startOfDayIsLocalMidnight() {
        assertEquals(at("2026-12-12 00:00"), WireTime.startOfDay("2026-12-12", zone))
    }

    @Test fun plusDaysCrossesMonthsAndYears() {
        assertEquals("2027-01-01", WireTime.plusDays("2026-12-31", 1))
        assertEquals("2026-02-28", WireTime.plusDays("2026-03-01", -1))
    }

    @Test fun minuteAndSecondFloor() {
        assertEquals(at("2026-12-09 18:00"), WireTime.minute(at("2026-12-09 18:00:37")))
        assertEquals(Instant.ofEpochSecond(1797079267), WireTime.second(Instant.ofEpochMilli(1797079267750)))
    }
}
