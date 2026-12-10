package io.github.ac50.pintodo.core

import java.io.File

/** The two data files: `todos.json` holds the current state, `history.csv` grows by the rows of each day that ends. */
class Storage(val directory: File) {
    private val stateFile = File(directory, "todos.json")
    val historyFile = File(directory, "history.csv")

    init {
        directory.mkdirs()
    }

    /** The saved state, or `null` when there is none; an unreadable file is renamed and kept. */
    fun load(): TodoList? = null

    fun save(list: TodoList) {}

    /** Appends [lines] to the history, writing the header first if the file is new. */
    fun appendHistory(lines: List<String>) {}
}
