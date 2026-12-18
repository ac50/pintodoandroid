package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** The two data files: `todos.json` holds the current state, `history.csv` grows by the rows of each day that ends. */
class Storage(val directory: File) {
    private val stateFile = File(directory, "todos.json")
    val historyFile = File(directory, "history.csv")
    private val todosFile = stateFile
    private val stateJson = File(directory, "state.json")

    init {
        directory.mkdirs()
    }

    /** The saved state, or `null` when there is none; an unreadable file is renamed and kept. */
    fun load(): TodoList? {
        if (!stateFile.exists()) return null
        return try {
            decodeList(JSONObject(stateFile.readText()))
        } catch (e: Exception) {
            val stamp = Stamp.format(Instant.now(), "yyyyMMdd-HHmmss", ZoneId.systemDefault())
            stateFile.renameTo(File(directory, "todos.corrupt-$stamp.json"))
            null
        }
    }

    /** Writes the whole state atomically. */
    fun save(list: TodoList) {
        val temp = File(directory, "todos.json.tmp")
        write(temp, encodeList(list).toString(2))
        Files.move(temp.toPath(), stateFile.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    /** Reads todos.json, every results-<year>.json (years ascending) and state.json. Never fails.
     *  A data file that is unreadable is moved aside and its part starts empty; todos.json that is not version 2
     *  is renamed todos.v1.json (and history.csv history.v1.csv). Either, or a missing todos.json while state.json
     *  exists, resets lastSeq to 0 and epoch to null. The clock is raised to the largest stamp in the records. */
    fun loadBoard(): Board {
        var startOver = false
        var todos = emptyList<Todo>()
        if (!todosFile.exists()) {
            startOver = stateJson.exists()
        } else {
            when (val read = readRecords(todosFile, "todos", Wire::todo)) {
                is Read.Records -> todos = read.records
                Read.Old -> {
                    moveAside(todosFile, "todos.v1.json")
                    if (historyFile.exists()) moveAside(historyFile, "history.v1.csv")
                    startOver = true
                }
                Read.Broken -> {
                    moveAside(todosFile, "todos.corrupt-${now()}.json")
                    startOver = true
                }
            }
        }
        val results = ArrayList<DayResult>()
        val years = directory.listFiles().orEmpty()
            .filter { it.isFile }
            .mapNotNull { file -> RESULTS_NAME.matchEntire(file.name)?.let { it.groupValues[1] to file } }
            .sortedBy { it.first }
        for ((year, file) in years) {
            when (val read = readRecords(file, "results", Wire::result)) {
                is Read.Records -> results += read.records
                else -> {
                    moveAside(file, "results-$year.corrupt-${now()}.json")
                    startOver = true
                }
            }
        }
        var state = readState()
        if (startOver) state = state.copy(lastSeq = 0, epoch = null)
        val stamps = todos.flatMap { it.stamps.values } + results.flatMap { it.stamps.values }
        return Board(todos, results, state.copy(clock = maxOf(state.clock, stamps.maxOrNull() ?: 0)))
    }

    /** Writes the files whose content differs from [over] (all of them when [over] is null): todos.json first, then
     *  each changed results-<year>.json, state.json last. Each file is written whole and atomically. Throws IOException. */
    fun save(board: Board, over: Board?) {
        // A missing todos.json is written even when the todos are unchanged.
        if (over == null || board.todos != over.todos || !todosFile.exists()) {
            val records = JSONArray()
            for (todo in board.todos) records.put(Wire.write(todo, local = true))
            writeAtomically(todosFile, JSONObject().put("version", 2).put("todos", records).toString(2))
        }
        val years = board.results.groupBy { it.day.take(4) }
        val before = over?.results?.groupBy { it.day.take(4) }
        for ((year, rows) in years.toSortedMap()) {
            if (before != null && before[year] == rows) continue
            val records = JSONArray()
            for (row in rows) records.put(Wire.write(row, local = true))
            writeAtomically(File(directory, "results-$year.json"), JSONObject().put("version", 2).put("results", records).toString())
        }
        if (over == null || board.state != over.state) {
            val state = board.state
            val json = JSONObject()
                .put("deviceId", jsonOrNull(state.deviceId))
                .put("epoch", jsonOrNull(state.epoch))
                .put("lastSeq", state.lastSeq)
                .put("clock", state.clock)
                .put("lastClosedDay", jsonOrNull(state.lastClosedDay))
            writeAtomically(stateJson, json.toString(2))
        }
    }

    private sealed interface Read<out T> {
        class Records<T>(val records: List<T>) : Read<T>
        object Old : Read<Nothing>
        object Broken : Read<Nothing>
    }

    /** The records under [key] of a version 2 file; Old for a JSON object that is not version 2, Broken for the rest. */
    private fun <T> readRecords(file: File, key: String, record: (Any?) -> T): Read<T> = try {
        val root = Wire.parse(file.readText()) as? JSONObject ?: throw WireException("not an object")
        val version = root.opt("version")
        if (!root.has("version") || !(version == 2 || version == 2L)) {
            Read.Old
        } else {
            val array = root.wireArray(key)
            Read.Records(List(array.length()) { record(array.opt(it)) })
        }
    } catch (e: IOException) {
        Read.Broken
    } catch (e: WireException) {
        Read.Broken
    }

    private fun readState(): DeviceState = try {
        val root = Wire.parse(stateJson.readText()) as? JSONObject ?: throw WireException("not an object")
        val day = root.wireStringOrNull("lastClosedDay")
        if (day != null && !WireTime.isDay(day)) throw WireException("lastClosedDay: not a day")
        DeviceState(
            root.wireStringOrNull("deviceId"), root.wireStringOrNull("epoch"),
            root.wireLong("lastSeq"), root.wireLong("clock"), day,
        )
    } catch (e: IOException) {
        DeviceState()
    } catch (e: WireException) {
        DeviceState()
    }

    private fun now() = Stamp.format(Instant.now(), "yyyyMMdd-HHmmss", ZoneId.systemDefault())

    /** Renames [file] to [name]; when that exists, puts the time before the extension. */
    private fun moveAside(file: File, name: String) {
        var target = File(directory, name)
        if (target.exists()) target = File(directory, name.substringBeforeLast('.') + "-${now()}." + name.substringAfterLast('.'))
        file.renameTo(target)
    }

    private fun writeAtomically(file: File, text: String) {
        val temp = File(directory, file.name + ".tmp")
        write(temp, text)
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    /** Appends [lines] to the history, writing the header first if the file is new. */
    fun appendHistory(lines: List<String>) {
        if (lines.isEmpty()) return
        // The byte-order mark makes Excel read the file as UTF-8.
        val header = if (historyFile.exists()) "" else "\uFEFF${History.HEADER}\n"
        write(historyFile, header + lines.joinToString("") { "$it\n" }, append = true)
    }

    /** Writes [text] and waits until it is on disk, so a power loss right afterwards cannot leave the file empty. */
    private fun write(file: File, text: String, append: Boolean = false) = FileOutputStream(file, append).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }

    private fun decodeList(json: JSONObject): TodoList {
        val array = json.getJSONArray("todos")
        return TodoList(json.getString("day"), List(array.length()) { decodeTodo(array.getJSONObject(it)) })
    }

    private fun decodeTodo(json: JSONObject) = Todo(
        UUID.fromString(json.getString("id")),
        json.getString("title"),
        json.getBoolean("isDaily"),
        json.time("remindAt"),
        json.time("dueAt"),
        json.time("completedAt"),
    )

    private fun JSONObject.time(key: String) = if (isNull(key)) null else Instant.parse(getString(key))

    private fun encodeList(list: TodoList) = JSONObject().put("day", list.day).put("todos", JSONArray(list.todos.map(::encodeTodo)))

    private fun encodeTodo(todo: Todo) = JSONObject().apply {
        put("id", todo.id.toString().uppercase())
        put("title", todo.title)
        put("isDaily", todo.isDaily)
        for ((key, time) in listOf("remindAt" to todo.remindAt, "dueAt" to todo.dueAt, "completedAt" to todo.completedAt)) {
            if (time != null) put(key, time.truncatedTo(ChronoUnit.SECONDS).toString())
        }
    }

    private companion object {
        val RESULTS_NAME = Regex("^results-([0-9]{4})\\.json$")
    }
}
