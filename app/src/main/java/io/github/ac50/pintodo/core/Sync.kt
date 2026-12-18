package io.github.ac50.pintodo.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The most records, todos and rows together, that one /v1/sync request carries (5.8). */
const val SYNC_BATCH_LIMIT = 200

/** One POST /v1/sync (5.8). */
data class SyncRequest(val deviceId: String, val since: Long, val todos: List<Todo>, val results: List<DayResult>) {
    /** The /v1/sync body (5.8): deviceId, since, and the records in wire form without the local keys. */
    fun toWire(): JSONObject {
        val body = JSONObject()
        val pairs: List<Pair<String, Any>> = listOf(
            "deviceId" to deviceId,
            "since" to since,
            "todos" to jsonArray(todos.map { Wire.write(it, local = false) }),
            "results" to jsonArray(results.map { Wire.write(it, local = false) }),
        )
        for ((key, value) in pairs) body.put(key, value)
        return body
    }
}

/** The 200 answer of /v1/sync (5.8). */
data class SyncResponse(
    val epoch: String, val seq: Long, val more: Boolean,
    val todos: List<Todo>, val results: List<DayResult>,
    /** Read leniently: entries that cannot name a local record are dropped; "reason" is not kept. */
    val rejected: List<RecordKey>,
    val clock: Long,
) {
    companion object {
        /** A 200 answer of /v1/sync: epoch, seq, more, clock and the records as strictly as Wire reads them;
         *  "rejected" must be an array, but no entry in it ever makes the answer unreadable. WireException otherwise. */
        fun fromWire(json: Any?): SyncResponse {
            val body = json as? JSONObject ?: throw WireException("the response is not an object")
            return SyncResponse(
                epoch = body.wireString("epoch"),
                seq = body.wireLong("seq"),
                more = body.wireBool("more"),
                todos = body.wireArray("todos").items().map { Wire.todo(it) },
                results = body.wireArray("results").items().map { Wire.result(it) },
                rejected = body.wireArray("rejected").items().mapNotNull { rejectedKey(it) },
                clock = body.wireLong("clock"),
            )
        }

        /** The record one "rejected" entry names, or null when it names none here. The day is kept as the server
         *  echoes it, unchecked (it may be an unpadded "2026-12-9"); a result entry without a string day is
         *  dropped, as a null day would name the todo itself. */
        private fun rejectedKey(entry: Any?): RecordKey? {
            val item = entry as? JSONObject ?: return null
            return when (item.opt("kind")) {
                "todo" -> item.idOrNull("id")?.let { RecordKey(it, null) }
                "result" -> {
                    val id = item.idOrNull("todoId") ?: return null
                    val day = item.opt("day") as? String ?: return null
                    RecordKey(id, day)
                }
                else -> null
            }
        }

        private fun JSONObject.idOrNull(key: String): UUID? = (opt(key) as? String)?.let { Ids.parse(it) }
    }
}

/** One record as it went out: which record, and its stamps at that moment (field key → stamp). */
data class SentRecord(val key: RecordKey, val stamps: Map<String, Long>)

/** The records of one request, and each as it went out, in the order they were put in. */
data class SyncBatch(val todos: List<Todo>, val results: List<DayResult>, val sent: List<SentRecord>)

/** The board after a response, whether it restarted (5.9 重新开始), and whether to sync once more right away. */
data class ApplyOutcome(val board: Board, val restart: Boolean, val syncAgain: Boolean)

/** Up to [limit] records with pending fields and no rejected mark, a todo kept with its rows (5.9 同步一次, step 1). */
fun Board.outgoing(limit: Int = SYNC_BATCH_LIMIT): SyncBatch {
    val queuedTodos = todos.filter { it.isQueued }
    val queuedRows = results.filter { it.isQueued }
    val rowsOf = queuedRows.groupBy { it.todoId }
    val going = queuedTodos.map { it.id }.toSet()
    // A todo with its own rows is one group; a row whose todo is not going out is a group of its own, after them.
    val groups = queuedTodos.map { listOf(it) to rowsOf[it.id].orEmpty() } +
        queuedRows.filter { it.todoId !in going }.map { emptyList<Todo>() to listOf(it) }

    val todosOut = mutableListOf<Todo>()
    val rowsOut = mutableListOf<DayResult>()
    val sent = mutableListOf<SentRecord>()
    fun include(groupTodos: List<Todo>, groupRows: List<DayResult>) {
        todosOut += groupTodos
        rowsOut += groupRows
        sent += groupTodos.map { it.asSent() } + groupRows.map { it.asSent() }
    }
    for ((groupTodos, groupRows) in groups) {
        if (groupTodos.size + groupRows.size <= limit - sent.size) {
            include(groupTodos, groupRows)
            continue
        }
        // A group bigger than a whole batch goes out in part rather than never.
        if (sent.isEmpty()) {
            val firstTodos = groupTodos.take(limit)
            include(firstTodos, groupRows.take(limit - firstTodos.size))
        }
        break
    }
    return SyncBatch(todosOut, rowsOut, sent)
}

/** 5.9 同步一次, step 2, and 重新开始 when the response calls for it. Step 2.6 (refresh, alarms) is the app's. */
fun Board.applyResponse(response: SyncResponse, sent: List<SentRecord>, since: Long): ApplyOutcome {
    // A remembered epoch that differs, or a seq below the since sent, means the server's data was replaced.
    // Restarting before the records are laid over keeps every local value against an older backup.
    val restarting = (state.epoch != null && state.epoch != response.epoch) || response.seq < since
    val marked = if (restarting) restart(response.epoch) else confirmed(sent, response.rejected).flagged(response.rejected)
    val board = marked.copy(
        todos = laidOver<Todo, UUID>(marked.todos, response.todos, { it.id }, ::overlay) {
            it.copy(pending = emptySet(), rejected = false)
        },
        results = laidOver<DayResult, RecordKey>(marked.results, response.results, { it.key }, ::overlay) {
            it.copy(pending = emptySet(), rejected = false)
        },
        state = marked.state.copy(
            lastSeq = if (restarting) 0 else response.seq,
            epoch = response.epoch,
            clock = maxOf(marked.state.clock, response.clock),
        ),
    )
    val unsent = board.todos.any { it.isQueued } || board.results.any { it.isQueued }
    return ApplyOutcome(board, restarting, restarting || response.more || unsent)
}

/** 重新开始: lastSeq 0, every field of every record pending, no rejected marks, epoch as given. */
fun Board.restart(epoch: String?): Board = copy(
    todos = todos.map { it.copy(pending = TodoField.entries.toSet(), rejected = false) },
    results = results.map { it.copy(pending = ResultField.entries.toSet(), rejected = false) },
    state = state.copy(lastSeq = 0, epoch = epoch),
)

/** How many records (todos and rows) carry the rejected mark (5.11 "有 N 条没同步上去"). */
val Board.rejectedCount: Int
    get() = todos.count { it.rejected } + results.count { it.rejected }

/** [local] with every field not in its pending set taken, value and stamp, from [server]; createdAt from the
 *  server too; pending and rejected stay local. */
internal fun overlay(local: Todo, server: Todo): Todo {
    fun <T> pick(field: TodoField, mine: T, theirs: T): T = if (field in local.pending) mine else theirs
    return local.copy(
        title = pick(TodoField.TITLE, local.title, server.title),
        isDaily = pick(TodoField.IS_DAILY, local.isDaily, server.isDaily),
        remindAt = pick(TodoField.REMIND_AT, local.remindAt, server.remindAt),
        dueAt = pick(TodoField.DUE_AT, local.dueAt, server.dueAt),
        completedAt = pick(TodoField.COMPLETED_AT, local.completedAt, server.completedAt),
        urgency = pick(TodoField.URGENCY, local.urgency, server.urgency),
        importance = pick(TodoField.IMPORTANCE, local.importance, server.importance),
        position = pick(TodoField.POSITION, local.position, server.position),
        deletedAt = pick(TodoField.DELETED_AT, local.deletedAt, server.deletedAt),
        createdAt = server.createdAt,
        stamps = TodoField.entries.associateWith { pick(it, local.stamps.getValue(it), server.stamps.getValue(it)) },
    )
}

internal fun overlay(local: DayResult, server: DayResult): DayResult {
    fun <T> pick(field: ResultField, mine: T, theirs: T): T = if (field in local.pending) mine else theirs
    return local.copy(
        title = pick(ResultField.TITLE, local.title, server.title),
        isDaily = pick(ResultField.IS_DAILY, local.isDaily, server.isDaily),
        urgency = pick(ResultField.URGENCY, local.urgency, server.urgency),
        importance = pick(ResultField.IMPORTANCE, local.importance, server.importance),
        remindAt = pick(ResultField.REMIND_AT, local.remindAt, server.remindAt),
        dueAt = pick(ResultField.DUE_AT, local.dueAt, server.dueAt),
        completedAt = pick(ResultField.COMPLETED_AT, local.completedAt, server.completedAt),
        stamps = ResultField.entries.associateWith { pick(it, local.stamps.getValue(it), server.stamps.getValue(it)) },
    )
}

/** Has pending fields and no rejected mark: it goes out with a coming batch (5.9). */
private val Todo.isQueued: Boolean get() = pending.isNotEmpty() && !rejected
private val DayResult.isQueued: Boolean get() = pending.isNotEmpty() && !rejected

/** Step 2.2: of each record sent and not rejected, a pending field whose stamp is still the one sent is on the
 *  server now; one changed while the request was out (its stamp moved) stays pending. */
private fun Board.confirmed(sent: List<SentRecord>, rejected: List<RecordKey>): Board {
    val refused = rejected.toSet()
    val stampsSent = sent.filter { it.key !in refused }.associate { it.key to it.stamps }
    return copy(
        todos = todos.map { todo ->
            val stamps = stampsSent[todo.key] ?: return@map todo
            todo.copy(pending = todo.pending.filter { stamps[it.key] != todo.stamps.getValue(it) }.toSet())
        },
        results = results.map { row ->
            val stamps = stampsSent[row.key] ?: return@map row
            row.copy(pending = row.pending.filter { stamps[it.key] != row.stamps.getValue(it) }.toSet())
        },
    )
}

/** Step 2.3: each rejected record held here gets the mark, its pending fields as they are; it is not sent again
 *  until it changes here. */
private fun Board.flagged(rejected: List<RecordKey>): Board {
    val refused = rejected.toSet()
    return copy(
        todos = todos.map { if (it.key in refused) it.copy(rejected = true) else it },
        results = results.map { if (it.key in refused) it.copy(rejected = true) else it },
    )
}

/** Step 2.4: each of [incoming] in turn, a record known here [merge]d in place, a new one appended as [fresh]
 *  makes it. Stamps are not compared; one key never gets a second record. */
private fun <R, K> laidOver(local: List<R>, incoming: List<R>, key: (R) -> K, merge: (R, R) -> R, fresh: (R) -> R): List<R> {
    val records = local.toMutableList()
    val at = HashMap<K, Int>()
    records.forEachIndexed { i, record -> at.putIfAbsent(key(record), i) }
    for (server in incoming) {
        val i = at[key(server)]
        if (i == null) {
            at[key(server)] = records.size
            records += fresh(server)
        } else {
            records[i] = merge(records[i], server)
        }
    }
    return records
}

/** Every stamp under its field key, as the record goes out. */
private fun Todo.asSent(): SentRecord = SentRecord(key, TodoField.entries.associate { it.key to stamps.getValue(it) })
private fun DayResult.asSent(): SentRecord = SentRecord(key, ResultField.entries.associate { it.key to stamps.getValue(it) })

private fun JSONArray.items(): List<Any?> = (0 until length()).map { opt(it) }

private fun jsonArray(items: List<JSONObject>): JSONArray {
    val array = JSONArray()
    for (item in items) array.put(item)
    return array
}
