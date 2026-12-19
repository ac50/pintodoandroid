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

/** The data files of 5.10: todos.json, results-<year>.json and state.json, each written whole and atomically. */
class Storage(val directory: File) {
    private val todosFile = File(directory, "todos.json")
    private val stateJson = File(directory, "state.json")

    init {
        directory.mkdirs()
    }

    /** Reads todos.json, every results-<year>.json (years ascending) and state.json. Never fails.
     *  A data file that is unreadable is moved aside and its part starts empty; todos.json that is not version 2
     *  is renamed todos.v1.json (and history.csv history.v1.csv). Either, or a missing todos.json while state.json
     *  exists, resets lastSeq to 0 and epoch to null, and the reset is written to state.json at once (5.10); an
     *  unreadable year file is moved aside only after that write. The clock is raised to the largest stamp in the
     *  records. */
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
                    File(directory, "history.csv").let { if (it.exists()) moveAside(it, "history.v1.csv") }
                    startOver = true
                }
                Read.Broken -> {
                    moveAside(todosFile, "todos.corrupt-${now()}.json")
                    startOver = true
                }
            }
        }
        val results = ArrayList<DayResult>()
        // Unreadable year files; they are moved aside only once the reset is on disk (below).
        val broken = ArrayList<Pair<File, String>>()
        val years = directory.listFiles().orEmpty()
            .filter { it.isFile }
            .mapNotNull { file -> RESULTS_NAME.matchEntire(file.name)?.let { it.groupValues[1] to file } }
            .sortedBy { it.first }
        for ((year, file) in years) {
            when (val read = readRecords(file, "results", Wire::result)) {
                is Read.Records -> results += read.records
                else -> {
                    broken += file to "results-$year.corrupt-${now()}.json"
                    startOver = true
                }
            }
        }
        val stored = readState()
        val state = if (startOver) stored.copy(lastSeq = 0, epoch = null) else stored
        val stamps = todos.flatMap { it.stamps.values } + results.flatMap { it.stamps.values }
        val board = Board(todos, results, state.copy(clock = maxOf(state.clock, stamps.maxOrNull() ?: 0)))
        // The reset cannot wait for the next save: once a broken year file is gone nothing shows the reset any more,
        // and a process killed before that save would sync on from the old lastSeq, never to fetch again the rows the
        // file held. So it is written first; when that fails the file stays, to be found again at the next start.
        // (A todos.json moved aside needs no such care: a missing todos.json next to state.json is found again.)
        val reset = state.lastSeq != stored.lastSeq || state.epoch != stored.epoch
        val written = try {
            if (reset) writeState(board.state)
            true
        } catch (e: IOException) {
            false
        }
        if (written) for ((file, name) in broken) moveAside(file, name)
        return board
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
        if (over == null || board.state != over.state) writeState(board.state)
    }

    private fun writeState(state: DeviceState) {
        val json = JSONObject()
            .put("deviceId", jsonOrNull(state.deviceId))
            .put("epoch", jsonOrNull(state.epoch))
            .put("lastSeq", state.lastSeq)
            .put("clock", state.clock)
            .put("lastClosedDay", jsonOrNull(state.lastClosedDay))
        writeAtomically(stateJson, json.toString(2))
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

    /** Writes [text] and waits until it is on disk, so a power loss right afterwards cannot leave the file empty. */
    private fun write(file: File, text: String) = FileOutputStream(file).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }

    private companion object {
        val RESULTS_NAME = Regex("^results-([0-9]{4})\\.json$")
    }
}
