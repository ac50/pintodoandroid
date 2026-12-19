package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionTest {
    @Test fun keysCompareByBytes() {
        assertTrue(compareUtf8("Z", "a") < 0)
        assertTrue(compareUtf8("V", "VV") < 0)
        assertEquals(0, compareUtf8("a", "a"))
    }

    @Test fun validKeys() {
        assertTrue(Position.isValid("a0V"))
        assertFalse(Position.isValid(""))
        assertFalse(Position.isValid("a0"))
        assertFalse(Position.isValid("a-b"))
        assertFalse(Position.isValid("é"))
    }

    @Test fun idsCompareAsUppercaseText() {
        val a = Ids.parse("7f000000-0000-4000-8000-000000000000")!!
        val b = Ids.parse("80000000-0000-4000-8000-000000000000")!!
        assertTrue(Ids.compare(a, b) < 0)
        assertTrue(a.compareTo(b) > 0)
        assertEquals("7F000000-0000-4000-8000-000000000000", Ids.text(a))
    }

    @Test fun idParsingIsStrict() {
        assertNull(Ids.parse("1-2-3-4-5"))
        assertNull(Ids.parse("todo-1"))
        assertNull(Ids.parse("7F000000-0000-4000-8000-00000000000"))
        assertNull(Ids.parse(" 7F000000-0000-4000-8000-000000000000"))
    }

    @Test fun utf8OrderIsNotUtf16Order() {
        assertTrue(compareUtf8("Ａ", "😀") < 0)
        assertTrue("Ａ".compareTo("😀") > 0)
    }
}
