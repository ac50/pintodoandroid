package io.github.ac50.pintodo.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class StorageTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var storage: Storage

    private val sample = TodoList(
        "2026-12-09",
        listOf(
            Todo(title = "运动", isDaily = true, remindAt = at("2026-12-09 20:00"), dueAt = at("2026-12-09 21:00"), completedAt = at("2026-12-09 20:41")),
            Todo(title = "提交报销单"),
        ),
    )

    private val stateFile get() = File(folder.root, "todos.json")
    private val historyFile get() = File(folder.root, "history.csv")

    @Before fun setUp() {
        storage = Storage(folder.root)
    }

    @Test fun loadReturnsNullWhenNoFile() {
        assertNull(storage.load())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun saveThenLoadRoundTrips() {
        storage.save(sample)
        assertEquals(sample, storage.load())
    }

    @Test fun savedDayIsPlainString() {
        storage.save(sample)
        assertEquals("2026-12-09", JSONObject(stateFile.readText()).getString("day"))
    }

    @Test fun loadMovesCorruptFileAside() {
        stateFile.writeText("not json")

        assertNull(storage.load())

        assertFalse(stateFile.exists())
        val kept = folder.root.list()!!.toList()
        assertEquals(1, kept.size)
        assertTrue(kept.single().startsWith("todos.corrupt-"))
        assertArrayEquals("not json".toByteArray(), File(folder.root, kept.single()).readBytes())
    }

    @Test fun appendHistoryCreatesFileWithBomAndHeader() {
        storage.appendHistory(listOf("a,b"))
        val expected = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "日期,事项,类型,最晚完成,完成时间\na,b\n".toByteArray()
        assertArrayEquals(expected, historyFile.readBytes())
    }

    @Test fun appendHistoryDoesNotRepeatHeader() {
        storage.appendHistory(listOf("a,b"))
        storage.appendHistory(listOf("c"))
        val text = historyFile.readText()
        assertTrue(text.endsWith("a,b\nc\n"))
        assertEquals(2, text.split("日期,事项").size)
    }

    @Test fun appendHistoryIgnoresEmpty() {
        storage.appendHistory(emptyList())
        assertFalse(historyFile.exists())
    }

    @Test fun loadReadsFileWrittenByMac() {
        stateFile.writeText("""
            {
              "day" : "2026-12-09",
              "todos" : [
                {
                  "completedAt" : "2026-12-09T12:41:00Z",
                  "dueAt" : "2026-12-09T13:00:00Z",
                  "id" : "0F6B2C1E-6A9B-4E3B-9C55-1D2E3F4A5B6C",
                  "isDaily" : true,
                  "remindAt" : "2026-12-09T12:00:00Z",
                  "title" : "运动"
                },
                { "id" : "8D3F0A2B-1C4D-4E5F-8A9B-0C1D2E3F4A5B", "isDaily" : false, "title" : "提交报销单" }
              ]
            }
        """.trimIndent())
        assertEquals(
            TodoList(
                "2026-12-09",
                listOf(
                    Todo(UUID.fromString("0f6b2c1e-6a9b-4e3b-9c55-1d2e3f4a5b6c"), "运动", true, at("2026-12-09 20:00"), at("2026-12-09 21:00"), at("2026-12-09 20:41")),
                    Todo(UUID.fromString("8d3f0a2b-1c4d-4e5f-8a9b-0c1d2e3f4a5b"), "提交报销单"),
                ),
            ),
            storage.load(),
        )
    }

    @Test fun saveWritesWholeSecondsUppercaseIdsAndOmitsNulls() {
        val id = UUID.fromString("0f6b2c1e-6a9b-4e3b-9c55-1d2e3f4a5b6c")
        storage.save(TodoList("2026-12-09", listOf(Todo(id, "t", completedAt = at("2026-12-09 20:41:07").plusMillis(250)))))
        val todo = JSONObject(stateFile.readText()).getJSONArray("todos").getJSONObject(0)
        assertEquals("0F6B2C1E-6A9B-4E3B-9C55-1D2E3F4A5B6C", todo.getString("id"))
        assertEquals("2026-12-09T12:41:07Z", todo.getString("completedAt"))
        assertFalse(todo.has("remindAt"))
        assertFalse(todo.has("dueAt"))
    }

    @Test fun saveLeavesOnlyTheStateFile() {
        storage.save(sample)
        assertEquals(listOf("todos.json"), folder.root.list()!!.toList())
    }
}
