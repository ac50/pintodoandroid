package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant
import java.util.UUID

/** The nine fields of a todo that carry a stamp (design 5.2), in the order they are written. */
enum class TodoField(val key: String) {
    TITLE("title"), IS_DAILY("isDaily"), REMIND_AT("remindAt"), DUE_AT("dueAt"), COMPLETED_AT("completedAt"),
    URGENCY("urgency"), IMPORTANCE("importance"), POSITION("position"), DELETED_AT("deletedAt");

    companion object {
        val ZERO_STAMPS: Map<TodoField, Long> = entries.associateWith { 0L }
        fun of(key: String): TodoField? = entries.firstOrNull { it.key == key }
    }
}

/** The seven fields of a result row that carry a stamp (design 5.3), in the order they are written. */
enum class ResultField(val key: String) {
    TITLE("title"), IS_DAILY("isDaily"), URGENCY("urgency"), IMPORTANCE("importance"),
    REMIND_AT("remindAt"), DUE_AT("dueAt"), COMPLETED_AT("completedAt");

    companion object {
        val ZERO_STAMPS: Map<ResultField, Long> = entries.associateWith { 0L }
        fun of(key: String): ResultField? = entries.firstOrNull { it.key == key }
    }
}

/** Names one record: a todo (day null) or its result row for one day. */
data class RecordKey(val todoId: UUID, val day: String?)

/** What became of a todo on one day (design 5.3); title to importance are the todo as it was when the row was written. */
data class DayResult(
    val todoId: UUID, val day: String, val title: String, val isDaily: Boolean,
    val urgency: Int, val importance: Int,
    val remindAt: Instant?, val dueAt: Instant?, val completedAt: Instant?,
    val stamps: Map<ResultField, Long> = ResultField.ZERO_STAMPS, // always all seven keys
    val pending: Set<ResultField> = emptySet(),
    val rejected: Boolean = false,
) {
    val key: RecordKey get() = RecordKey(todoId, day)
}

val Todo.key: RecordKey get() = RecordKey(id, null)

/** JSON that does not read by the rules of design 5.8. */
class WireException(message: String) : Exception(message)

/** Records in the wire format of design 5.2 and 5.3, and in the local form that adds "pending" and "rejected" (5.10). */
object Wire {
    /** Reads a 5.2 record as strictly as the server checks it (5.8); "pending" and "rejected" are optional local keys. */
    fun todo(json: Any?): Todo {
        val record = json as? JSONObject ?: throw WireException("a todo is not an object")
        return Todo(
            id = record.wireId("id"),
            title = record.wireTitle(),
            isDaily = record.wireBool("isDaily"),
            remindAt = record.wireTime("remindAt"),
            dueAt = record.wireTime("dueAt"),
            completedAt = record.wireTime("completedAt"),
            createdAt = record.wireTime("createdAt") ?: throw WireException("createdAt: null"),
            urgency = record.wireLevel("urgency"),
            importance = record.wireLevel("importance"),
            position = record.wireString("position").takeIf { Position.isValid(it) }
                ?: throw WireException("position: not a position key"),
            deletedAt = record.wireTime("deletedAt"),
            stamps = record.wireStamps(TodoField.entries) { it.key },
            pending = record.localPending { TodoField.of(it) },
            rejected = record.localRejected(),
        )
    }

    fun result(json: Any?): DayResult {
        val record = json as? JSONObject ?: throw WireException("a result is not an object")
        return DayResult(
            todoId = record.wireId("todoId"),
            day = record.wireString("day").takeIf { WireTime.isDay(it) } ?: throw WireException("day: not a yyyy-MM-dd day"),
            title = record.wireTitle(),
            isDaily = record.wireBool("isDaily"),
            urgency = record.wireLevel("urgency"),
            importance = record.wireLevel("importance"),
            remindAt = record.wireTime("remindAt"),
            dueAt = record.wireTime("dueAt"),
            completedAt = record.wireTime("completedAt"),
            stamps = record.wireStamps(ResultField.entries) { it.key },
            pending = record.localPending { ResultField.of(it) },
            rejected = record.localRejected(),
        )
    }

    /** Every key, JSONObject.NULL for none, times by WireTime.format, the id uppercase.
     *  [local] adds "pending" (field names) and "rejected". */
    fun write(todo: Todo, local: Boolean): JSONObject = JSONObject().putEach(listOf(
        "id" to Ids.text(todo.id),
        "createdAt" to WireTime.format(todo.createdAt),
        "title" to todo.title,
        "isDaily" to todo.isDaily,
        "remindAt" to text(todo.remindAt),
        "dueAt" to text(todo.dueAt),
        "completedAt" to text(todo.completedAt),
        "urgency" to todo.urgency.toLong(),
        "importance" to todo.importance.toLong(),
        "position" to todo.position,
        "deletedAt" to text(todo.deletedAt),
        "stamps" to JSONObject().putEach(TodoField.entries.map { it.key to todo.stamps.getValue(it) }),
    )).putLocal(local, TodoField.entries.filter { it in todo.pending }.map { it.key }, todo.rejected)

    fun write(result: DayResult, local: Boolean): JSONObject = JSONObject().putEach(listOf(
        "todoId" to Ids.text(result.todoId),
        "day" to result.day,
        "title" to result.title,
        "isDaily" to result.isDaily,
        "urgency" to result.urgency.toLong(),
        "importance" to result.importance.toLong(),
        "remindAt" to text(result.remindAt),
        "dueAt" to text(result.dueAt),
        "completedAt" to text(result.completedAt),
        "stamps" to JSONObject().putEach(ResultField.entries.map { it.key to result.stamps.getValue(it) }),
    )).putLocal(local, ResultField.entries.filter { it in result.pending }.map { it.key }, result.rejected)

    /** The value JSONTokener(text).nextValue() reads; WireException when it throws. Both org.json libraries let
     *  some non-JSON through (an unquoted word is a string), so callers check for the type they need. */
    fun parse(text: String): Any = try {
        JSONTokener(text).nextValue()
    } catch (e: JSONException) {
        throw WireException("not JSON: ${e.message}")
    }

    private fun text(time: Instant?): String? = time?.let { WireTime.format(it) }

    /** Puts each pair in order through put(String, Any), null as JSONObject.NULL. */
    private fun JSONObject.putEach(pairs: List<Pair<String, Any?>>): JSONObject {
        for ((key, value) in pairs) put(key, jsonOrNull(value))
        return this
    }

    /** With [local], adds "pending" ([pending] in order) and "rejected". */
    private fun JSONObject.putLocal(local: Boolean, pending: List<String>, rejected: Boolean): JSONObject {
        if (!local) return this
        val names = JSONArray()
        for (name in pending) names.put(name)
        return putEach(listOf("pending" to names, "rejected" to rejected))
    }

    private fun JSONObject.wireId(key: String): UUID = Ids.parse(wireString(key)) ?: throw WireException("$key: not an id")

    // Not trimmed: the server keeps a title of spaces too (5.8).
    private fun JSONObject.wireTitle(): String = wireString("title").takeIf { it.isNotEmpty() } ?: throw WireException("title: empty")

    private fun JSONObject.wireLevel(key: String): Int =
        wireLong(key).takeIf { it in 1L..3L }?.toInt() ?: throw WireException("$key: not 1, 2 or 3")

    /** "stamps" holds a non-negative whole number for each of [fields]; its other keys are ignored. */
    private fun <F> JSONObject.wireStamps(fields: List<F>, key: (F) -> String): Map<F, Long> {
        val stamps = wireObject("stamps")
        return fields.associateWith { field ->
            stamps.wireLong(key(field)).takeIf { it >= 0 } ?: throw WireException("stamps: ${key(field)} is negative")
        }
    }

    /** The optional local "pending": names that [field] knows. Missing is empty. */
    private fun <F : Any> JSONObject.localPending(field: (String) -> F?): Set<F> {
        if (!has("pending")) return emptySet()
        val names = wireArray("pending")
        return (0 until names.length()).map { i ->
            val name = names.opt(i)
            (name as? String)?.let(field) ?: throw WireException("pending: $name is not a field")
        }.toSet()
    }

    /** The optional local "rejected"; missing is false. */
    private fun JSONObject.localRejected(): Boolean = has("rejected") && wireBool("rejected")
}

// The typed readers: opt(key) and a type check of our own. Not the typed get…/opt… readers, because Android's turn
// "5" and "true" into the asked type and the unit tests' org.json does not always; not isNull, which is also true
// for a missing key. Each names the key in its WireException.

internal fun JSONObject.wireValue(key: String): Any = if (has(key)) opt(key) else throw WireException("missing $key")

internal fun JSONObject.wireString(key: String): String = wireValue(key) as? String ?: throw WireException("$key: not a string")

internal fun JSONObject.wireStringOrNull(key: String): String? {
    val value = wireValue(key)
    if (value === JSONObject.NULL) return null
    return value as? String ?: throw WireException("$key: not a string or null")
}

/** Int or Long only: 2.0, 1e3 and numbers beyond Long read as Double, BigDecimal or BigInteger. */
internal fun JSONObject.wireLong(key: String): Long = when (val value = wireValue(key)) {
    is Int -> value.toLong()
    is Long -> value
    else -> throw WireException("$key: not a whole number")
}

internal fun JSONObject.wireBool(key: String): Boolean = wireValue(key) as? Boolean ?: throw WireException("$key: not a boolean")

internal fun JSONObject.wireArray(key: String): JSONArray = wireValue(key) as? JSONArray ?: throw WireException("$key: not an array")

internal fun JSONObject.wireObject(key: String): JSONObject = wireValue(key) as? JSONObject ?: throw WireException("$key: not an object")

/** JSON null is null; otherwise a time by WireTime.parse. */
internal fun JSONObject.wireTime(key: String): Instant? =
    wireStringOrNull(key)?.let { WireTime.parse(it) ?: throw WireException("$key: not a time") }

/** [value], or JSONObject.NULL for null: put(key, null) removes the key in both org.json libraries. */
internal fun jsonOrNull(value: Any?): Any = value ?: JSONObject.NULL
