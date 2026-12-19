package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

class BoardStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val storage by lazy { Storage(folder.root) }

    private val stamp = 1797036000123L
    private val todo = Todo(
        id = UUID.fromString("11111111-1111-1111-1111-111111111111"),
        title = "write",
        createdAt = Instant.parse("2026-12-12T00:00:00Z"),
        stamps = TodoField.ZERO_STAMPS + (TodoField.TITLE to stamp),
        pending = setOf(TodoField.TITLE),
        rejected = true,
    )

    private fun row(day: String, title: String) = DayResult(
        UUID.fromString("22222222-2222-2222-2222-222222222222"), day, title, false, 2, 2, null, null, null,
    )

    private val board = Board(
        listOf(todo),
        listOf(row("2025-12-31", "old"), row("2026-01-01", "new")),
        DeviceState("D1", "e1", 12, stamp, "2025-12-31"),
    )

    private fun file(name: String) = File(folder.root, name)
    private fun names() = folder.root.list().orEmpty().sorted()
    private fun json(name: String) = Wire.parse(file(name).readText()) as JSONObject
    private fun state(deviceId: String?, epoch: String?, lastSeq: Long, clock: Long, lastClosedDay: String?) =
        JSONObject().put("deviceId", jsonOrNull(deviceId)).put("epoch", jsonOrNull(epoch))
            .put("lastSeq", lastSeq).put("clock", clock).put("lastClosedDay", jsonOrNull(lastClosedDay)).toString()

    @Test fun loadBoardIsEmptyWithoutFiles() {
        assertEquals(Board(), storage.loadBoard())
        assertEquals(emptyList<String>(), names())
    }

    @Test fun saveThenLoadRoundTrips() {
        storage.save(board, null)
        assertEquals(listOf("results-2025.json", "results-2026.json", "state.json", "todos.json"), names())
        assertEquals(board, storage.loadBoard())
    }

    @Test fun filesAreVersionTwoWithExplicitNulls() {
        val plain = board.copy(todos = listOf(todo.copy(remindAt = null)), state = board.state.copy(epoch = null))
        storage.save(plain, null)
        val todos = json("todos.json")
        assertEquals(2L, (todos.opt("version") as Number).toLong())
        val first = (todos.opt("todos") as JSONArray).opt(0) as JSONObject
        assertTrue(first.has("remindAt"))
        assertTrue(first.opt("remindAt") === JSONObject.NULL)
        assertTrue(first.has("pending"))
        val state = json("state.json")
        assertTrue(state.has("epoch"))
        assertTrue(state.opt("epoch") === JSONObject.NULL)
    }

    @Test fun saveWritesOnlyChangedFiles() {
        storage.save(board, null)
        file("results-2025.json").delete()
        val changed = board.copy(
            results = listOf(board.results[0], board.results[1].copy(title = "newer")),
            state = board.state.copy(lastSeq = 13),
        )
        storage.save(changed, board)
        assertFalse(file("results-2025.json").exists())
        assertTrue(file("todos.json").exists())
        assertEquals("newer", (((json("results-2026.json").opt("results")) as JSONArray).opt(0) as JSONObject).opt("title"))
        assertEquals(13L, (json("state.json").opt("lastSeq") as Number).toLong())
    }

    @Test fun aFailedResultsWriteLeavesStateUnwritten() {
        File(folder.root, "results-2026.json").apply { mkdir() }.let { File(it, "x").writeText("x") }
        try {
            storage.save(board, null)
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertTrue(file("todos.json").exists())
        assertFalse(file("state.json").exists())
    }

    @Test fun v1FilesAreRenamed() {
        val v1 = """{"day":"2026-12-09","todos":[]}"""
        file("todos.json").writeText(v1)
        file("history.csv").writeText("x")
        assertTrue(storage.loadBoard().todos.isEmpty())
        assertEquals(v1, file("todos.v1.json").readText())
        assertEquals("x", file("history.v1.csv").readText())
        assertFalse(file("todos.json").exists())
        assertFalse(file("history.csv").exists())
    }

    @Test fun corruptTodosFileIsMovedAsideAndSyncStartsOver() {
        file("state.json").writeText(state("D1", "e1", 12, 0, "2026-12-10"))
        file("todos.json").writeText("not json")
        val loaded = storage.loadBoard().state
        assertEquals(0L, loaded.lastSeq)
        assertNull(loaded.epoch)
        assertEquals("2026-12-10", loaded.lastClosedDay)
        assertEquals("D1", loaded.deviceId)
        val aside = names().filter { it.startsWith("todos.corrupt-") && it.endsWith(".json") }
        assertEquals(1, aside.size)
        assertEquals("not json", file(aside[0]).readText())
    }

    @Test fun corruptResultsFileIsMovedAsideAndSyncStartsOver() {
        storage.save(board, null)
        file("results-2026.json").writeText("not json")
        val loaded = storage.loadBoard()
        assertEquals(board.todos, loaded.todos)
        assertEquals(listOf(board.results[0]), loaded.results)
        assertEquals(0L, loaded.state.lastSeq)
        assertNull(loaded.state.epoch)
        assertEquals(1, names().count { it.startsWith("results-2026.corrupt-") })
        assertTrue(file("results-2025.json").exists())
    }

    @Test fun theResetForACorruptResultsFileSurvivesARestart() {
        storage.save(board, null)
        file("results-2026.json").writeText("not json")
        storage.loadBoard()
        // The bad file is gone now; only state.json can still say that sync starts over.
        val again = storage.loadBoard().state
        assertEquals(0L, again.lastSeq)
        assertNull(again.epoch)
        assertEquals("D1", again.deviceId)
        assertEquals("2025-12-31", again.lastClosedDay)
        assertEquals(stamp, again.clock)
        assertEquals(1, names().count { it.startsWith("results-2026.corrupt-") })
    }

    @Test fun aCorruptResultsFileStaysUntilTheResetIsWritten() {
        storage.save(board, null)
        file("results-2026.json").writeText("not json")
        // A directory where the temporary state file goes makes the state write fail.
        file("state.json.tmp").mkdir()
        val loaded = storage.loadBoard().state
        assertEquals(0L, loaded.lastSeq)
        assertNull(loaded.epoch)
        assertEquals("not json", file("results-2026.json").readText())
        assertEquals(12L, (json("state.json").opt("lastSeq") as Number).toLong())
        assertTrue(file("state.json.tmp").delete())
        storage.loadBoard()
        assertFalse(file("results-2026.json").exists())
        val again = storage.loadBoard().state
        assertEquals(0L, again.lastSeq)
        assertNull(again.epoch)
    }

    @Test fun missingTodosFileStartsSyncOver() {
        file("state.json").writeText(state(null, "e1", 12, 0, null))
        val loaded = storage.loadBoard().state
        assertEquals(0L, loaded.lastSeq)
        assertNull(loaded.epoch)
    }

    @Test fun clockIsRaisedToTheLargestStamp() {
        storage.save(board.copy(state = board.state.copy(clock = 5)), null)
        assertEquals(stamp, storage.loadBoard().state.clock)
    }
}
