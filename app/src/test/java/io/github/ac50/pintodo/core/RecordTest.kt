package io.github.ac50.pintodo.core

import io.github.ac50.pintodo.core.TodoField.TITLE
import io.github.ac50.pintodo.core.TodoField.URGENCY
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class RecordTest {
    private fun written(): JSONObject = Wire.write(Todo(title = "a"), local = false)

    @Test fun newFieldsHaveConstantDefaults() {
        val todo = Todo(title = "a")
        assertEquals(Instant.EPOCH, todo.createdAt)
        assertEquals(2, todo.urgency)
        assertEquals(2, todo.importance)
        assertEquals("V", todo.position)
        assertNull(todo.deletedAt)
        assertEquals(TodoField.entries.associateWith { 0L }, todo.stamps)
        assertTrue(todo.pending.isEmpty())
        assertFalse(todo.rejected)
    }

    @Test fun everyKeyIsWrittenWithJsonNull() {
        val todo = written()
        assertEquals(12, todo.length())
        assertTrue(todo.has("remindAt"))
        assertSame(JSONObject.NULL, todo.opt("remindAt"))
        assertEquals(9, (todo.opt("stamps") as JSONObject).length())
        assertFalse(todo.has("pending"))
        assertFalse(todo.has("rejected"))

        val row = DayResult(
            todoId = UUID.randomUUID(), day = "2026-12-12", title = "运动", isDaily = true, urgency = 2, importance = 3,
            remindAt = null, dueAt = null, completedAt = null,
        )
        val result = Wire.write(row, local = false)
        assertEquals(10, result.length())
        assertEquals(7, (result.opt("stamps") as JSONObject).length())
        assertTrue(result.has("completedAt"))
        assertSame(JSONObject.NULL, result.opt("completedAt"))
    }

    @Test fun localFormCarriesPendingAndRejected() {
        val todo = Todo(title = "运动", createdAt = at("2026-12-12 09:00"), pending = setOf(URGENCY, TITLE), rejected = true)
        val json = Wire.write(todo, local = true)
        assertEquals(setOf("title", "urgency"), (plain(json.opt("pending")) as List<*>).toSet())
        assertEquals(true, json.opt("rejected"))
        assertEquals(todo, Wire.todo(json))
    }

    @Test fun missingKeyIsNotNull() {
        val json = written()
        json.remove("remindAt")
        assertThrows(WireException::class.java) { Wire.todo(json) }
    }

    @Test fun numbersAndBooleansAreNotInterchangeable() {
        val changes: List<(JSONObject) -> Unit> = listOf(
            { it.put("isDaily", 1) },
            { it.put("isDaily", "true") },
            { it.put("urgency", true) },
            { it.put("title", 5) },
            { (it.opt("stamps") as JSONObject).put("title", "0") },
        )
        for ((i, change) in changes.withIndex()) {
            val json = written().also(change)
            assertThrows("change $i", WireException::class.java) { Wire.todo(json) }
        }
    }

    @Test fun wholeNumbersOnly() {
        fun withTitleStamp(stamp: Any): JSONObject = written().also { (it.opt("stamps") as JSONObject).put("title", stamp) }

        assertThrows(WireException::class.java) { Wire.todo(withTitleStamp(2.0)) }
        val decimal = Wire.parse(written().toString().replace("\"urgency\":2", "\"urgency\":2.0"))
        assertThrows(WireException::class.java) { Wire.todo(decimal) }
        assertEquals(2L, Wire.todo(withTitleStamp(2)).stamps[TITLE])
        assertEquals(1797036000123L, Wire.todo(withTitleStamp(1797036000123L)).stamps[TITLE])
    }

    @Test fun unknownPendingNameIsRejected() {
        val json = Wire.write(Todo(title = "a"), local = true)
        json.put("pending", JSONArray().put("note"))
        assertThrows(WireException::class.java) { Wire.todo(json) }
    }
}
