package io.github.ac50.pintodo.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTest {
    @Test fun hugsTheSideItsCentreIsNearer() {
        assertFalse(hugsRight(left = 0, width = 100, areaWidth = 1000))
        assertTrue(hugsRight(left = 900, width = 100, areaWidth = 1000))
        assertTrue(hugsRight(left = 451, width = 100, areaWidth = 1000))
    }

    @Test fun hugsLeftWhenExactlyCentred() = assertFalse(hugsRight(left = 450, width = 100, areaWidth = 1000))

    @Test fun hugsRightOnlyPastTheMiddleOfOddSizes() {
        assertFalse(hugsRight(left = 450, width = 101, areaWidth = 1001))
        assertTrue(hugsRight(left = 451, width = 101, areaWidth = 1001))
    }
}
