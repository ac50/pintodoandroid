package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** The verbatim copy of pintodoserver/spec-tests; app/build.gradle.kts passes its path as the system property "specTests". */
val specDir: File
    get() {
        val path = System.getProperty("specTests")
        if (path.isNullOrEmpty()) throw AssertionError("system property specTests is not set; run the tests through Gradle")
        return File(path)
    }

/** The files this client runs (design 5.14): the 13 names under 前置条件. merge.json is the server's. */
val CLIENT_SPEC_FILES: List<String> = listOf(
    "alerts.json", "dayclose.json", "days.json", "display.json", "edits.json", "exchanges.json", "export.json",
    "overlay.json", "placement.json", "positions.json", "records.json", "times.json", "toggle.json",
)

class SpecCase(val file: String, val json: JSONObject) {
    val name: String get() = string("name")

    /** "<file> — <name>"; every failure of the case is reported under it. */
    val label: String get() = "$file — $name"

    /** Cases without "zone" never ask. */
    val zone: ZoneId get() = ZoneId.of(string("zone"))

    /** The value under [key], JSONObject.NULL included; a missing key fails the case. */
    fun value(key: String): Any {
        if (!json.has(key)) throw AssertionError("$key is missing")
        return json.get(key)
    }

    fun obj(key: String): JSONObject = value(key) as? JSONObject ?: throw AssertionError("$key is not an object")
    fun array(key: String): JSONArray = value(key) as? JSONArray ?: throw AssertionError("$key is not an array")
    fun string(key: String): String = value(key) as? String ?: throw AssertionError("$key is not a string")
    fun stringOrNull(key: String): String? = specStringOrNull(value(key))
    fun long(key: String): Long = when (val v = value(key)) {
        is Int -> v.toLong()
        is Long -> v
        else -> throw AssertionError("$key is not an integer")
    }
    fun bool(key: String): Boolean = value(key) as? Boolean ?: throw AssertionError("$key is not a boolean")

    /** The time under [key], read by WireTime.parse; anything else fails the case. */
    fun time(key: String): Instant = WireTime.parse(string(key)) ?: throw AssertionError("$key is not a time")
}

val SpecCase.now: Instant get() = time("now")

/** The "cases" of [file], after checking that "file" equals [file] and "version" is 1. */
fun specCases(file: String): JSONArray {
    val root = JSONObject(File(specDir, file).readText())
    if (root.opt("file") != file) throw AssertionError("$file: \"file\" is ${root.opt("file")}")
    if (root.opt("version") != 1) throw AssertionError("$file: \"version\" is ${root.opt("version")}, expected 1")
    return root.opt("cases") as? JSONArray ?: throw AssertionError("$file: \"cases\" is not an array")
}

/** Runs [body] once per case. A case that throws (assertion or not) is recorded as "<label>: <message>" and the
 *  rest still run. At the end asserts that the number of cases run equals the length of "cases", then fails with
 *  every recorded message, one per line. */
fun runCases(file: String, body: (SpecCase) -> Unit) {
    val cases = specCases(file)
    val failures = mutableListOf<String>()
    var ran = 0
    for (i in 0 until cases.length()) {
        val case = SpecCase(file, cases.get(i) as? JSONObject ?: throw AssertionError("$file: case $i is not an object"))
        ran++
        try {
            body(case)
        } catch (e: Throwable) {
            failures += "${case.label}: ${e.message ?: e.toString()}"
        }
    }
    org.junit.Assert.assertEquals("$file: cases run", cases.length(), ran)
    if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n"))
}

/** JSON as plain Kotlin values, for comparing: JSONObject → Map, JSONArray → List, JSONObject.NULL → null,
 *  Int → Long; strings and booleans as they are. */
fun plain(value: Any?): Any? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> {
        val map = LinkedHashMap<String, Any?>()
        for (key in value.keys()) map[key] = plain(value.get(key))
        map
    }
    is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
    is Int -> value.toLong()
    is Long, is String, is Boolean -> value
    else -> throw AssertionError("not a plain JSON value: $value")
}

/** A JSON string or null as String?; anything else fails. */
fun specStringOrNull(value: Any?): String? = when {
    value == null || value === JSONObject.NULL -> null
    value is String -> value
    else -> throw AssertionError("not a string or null: $value")
}

/** A JSON time string → Instant, JSON null → null; anything else fails. */
fun specTime(value: Any?): Instant? = when {
    value == null || value === JSONObject.NULL -> null
    value is String -> WireTime.parse(value) ?: throw AssertionError("not a time: $value")
    else -> throw AssertionError("not a time or null: $value")
}

/** The records of a JSON array, each read by Wire.todo; JSON null or a missing key (null) is none. */
fun specTodos(value: Any?): List<Todo> = specItems(value).map { Wire.todo(it) }

/** The result rows of a JSON array, each read by Wire.result; JSON null or a missing key (null) is none. */
fun specResults(value: Any?): List<DayResult> = specItems(value).map { Wire.result(it) }

/** An id string that Ids.parse reads; anything else fails. */
fun specId(value: Any?): UUID = (value as? String)?.let { Ids.parse(it) } ?: throw AssertionError("not an id: $value")

/** The ids of a JSON array; JSON null or a missing key (null) is none. */
fun specIds(value: Any?): List<UUID> = specItems(value).map { specId(it) }

/** The items of a JSON array, as they are; JSON null or a missing key (null) is none, anything else fails. */
private fun specItems(value: Any?): List<Any?> = when {
    value == null || value === JSONObject.NULL -> emptyList()
    value is JSONArray -> (0 until value.length()).map { value.opt(it) }
    else -> throw AssertionError("not an array: $value")
}

/** The board of an operation case (format doc §3.6): todos, results, and clock as state.clock. */
fun specBoard(c: SpecCase): Board =
    Board(specTodos(c.value("todos")), specResults(c.value("results")), DeviceState(clock = c.long("clock")))

/** Format doc §1: each record in expect.changedTodos / changedResults equals its counterpart in [after]
 *  (new ones included); every other record of [after] equals the same record of [before]; no record of
 *  [before] is missing from [after]; after.state.clock equals expect.clock. */
fun assertChanged(c: SpecCase, before: Board, after: Board) {
    val expect = c.obj("expect")
    val changedTodos = specTodos(expect.opt("changedTodos")).associateBy { it.id }
    val changedResults = specResults(expect.opt("changedResults")).associateBy { it.key }
    val expectedTodos = before.todos.associate { it.id to it } + changedTodos
    val expectedResults = before.results.associate { it.key to it } + changedResults
    org.junit.Assert.assertEquals("todos", expectedTodos, after.todos.associateBy { it.id })
    org.junit.Assert.assertEquals("todo count", expectedTodos.size, after.todos.size)
    org.junit.Assert.assertEquals("results", expectedResults, after.results.associateBy { it.key })
    org.junit.Assert.assertEquals("result count", expectedResults.size, after.results.size)
    org.junit.Assert.assertEquals("clock", expect.opt("clock").let { plain(it) }, after.state.clock)
}
