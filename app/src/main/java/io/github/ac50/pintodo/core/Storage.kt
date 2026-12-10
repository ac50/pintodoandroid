package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
}
