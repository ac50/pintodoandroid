package io.github.ac50.pintodo.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RecordSpecTest {
    @Test fun recordsJson() = runCases("records.json") { c ->
        val json = c.value("json")
        val roundTrip: () -> JSONObject = when (val kind = c.string("kind")) {
            "todo" -> { { Wire.write(Wire.todo(json), local = false) } }
            "result" -> { { Wire.write(Wire.result(json), local = false) } }
            else -> throw AssertionError("unknown kind $kind")
        }
        if (c.bool("valid")) assertEquals(plain(c.value("canonical")), plain(roundTrip()))
        else assertThrows(WireException::class.java) { roundTrip() }
    }
}
