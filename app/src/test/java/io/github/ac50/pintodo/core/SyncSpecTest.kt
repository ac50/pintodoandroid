package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSpecTest {
    private fun sent(entry: JSONObject): SentRecord {
        val stamps = entry.getJSONObject("stamps")
        val map = stamps.keys().asSequence().associateWith { stamps.getLong(it) }
        return when (val kind = entry.getString("kind")) {
            "todo" -> SentRecord(RecordKey(specId(entry.getString("id")), null), map)
            "result" -> SentRecord(RecordKey(specId(entry.getString("todoId")), entry.getString("day")), map)
            else -> throw AssertionError("unknown kind $kind")
        }
    }

    @Test fun overlayJson() = runCases("overlay.json") { c ->
        val op = c.obj("op")
        if (op.getString("type") != "applyResponse") throw AssertionError("unknown op ${op.getString("type")}")
        val opState = op.getJSONObject("state")
        val board = specBoard(c)
        val before = board.copy(state = board.state.copy(
            lastSeq = opState.getLong("lastSeq"), epoch = specStringOrNull(opState.opt("epoch"))))
        val sentList = op.getJSONArray("sent").let { a -> (0 until a.length()).map { sent(a.getJSONObject(it)) } }
        val outcome = before.applyResponse(SyncResponse.fromWire(op.get("response")), sentList, op.getLong("since"))
        assertChanged(c, before, outcome.board)
        val expect = c.obj("expect")
        val state = expect.getJSONObject("state")
        assertEquals("lastSeq", state.getLong("lastSeq"), outcome.board.state.lastSeq)
        assertEquals("epoch", specStringOrNull(state.opt("epoch")), outcome.board.state.epoch)
        assertEquals("restart", expect.getBoolean("restart"), outcome.restart)
        assertEquals("syncAgain", expect.getBoolean("syncAgain"), outcome.syncAgain)
    }

    /** Format doc 3.5, the client's side: the request is written back in shape, the response is read. */
    @Test fun exchangesJson() = runCases("exchanges.json") { c ->
        // Refused exchanges carry a request broken on purpose and no response.
        if (c.long("status") != 200L) return@runCases
        val request = c.obj("request")
        val response = c.obj("response")

        val rawTodos = request.getJSONArray("todos")
        val rawResults = request.getJSONArray("results")
        val todos = (0 until rawTodos.length()).mapNotNull { readable { Wire.todo(rawTodos.opt(it)) } }
        val results = (0 until rawResults.length()).mapNotNull { readable { Wire.result(rawResults.opt(it)) } }
        if (todos.size == rawTodos.length() && results.size == rawResults.length()) {
            // Records go back through Wire.write, which uppercases ids and drops fractions of a second: what is
            // checked here is the request's outer shape and that no local key goes out.
            val expected = JSONObject()
            for (key in request.keys()) expected.put(key, request.get(key))
            expected.put("todos", jsonArray(todos.map { Wire.write(it, local = false) }))
            expected.put("results", jsonArray(results.map { Wire.write(it, local = false) }))
            val built = SyncRequest(request.getString("deviceId"), request.getLong("since"), todos, results)
            assertEquals("request", plain(expected), plain(built.toWire()))
        } else {
            assertTrue("an unreadable record is rejected by the server too", response.getJSONArray("rejected").length() > 0)
        }

        val read = SyncResponse.fromWire(response)
        assertEquals("epoch", response.getString("epoch"), read.epoch)
        assertEquals("seq", response.getLong("seq"), read.seq)
        assertEquals("more", response.getBoolean("more"), read.more)
        assertEquals("clock", response.getLong("clock"), read.clock)
        assertEquals("todos", response.getJSONArray("todos").length(), read.todos.size)
        assertEquals("results", response.getJSONArray("results").length(), read.results.size)
        val rejected = response.getJSONArray("rejected")
        assertEquals("rejected", (0 until rejected.length()).count { namesARecord(rejected.opt(it)) }, read.rejected.size)
    }

    private fun <T> readable(read: () -> T): T? = try {
        read()
    } catch (e: WireException) {
        null
    }

    private fun jsonArray(items: List<JSONObject>): JSONArray {
        val array = JSONArray()
        for (item in items) array.put(item)
        return array
    }

    /** The lenient rule for one "rejected" entry: a todo whose id Ids.parse reads, or a result whose todoId it
     *  reads and whose day is a string. */
    private fun namesARecord(entry: Any?): Boolean {
        val item = entry as? JSONObject ?: return false
        fun id(key: String) = (item.opt(key) as? String)?.let { Ids.parse(it) } != null
        return when (item.opt("kind")) {
            "todo" -> id("id")
            "result" -> id("todoId") && item.opt("day") is String
            else -> false
        }
    }
}
