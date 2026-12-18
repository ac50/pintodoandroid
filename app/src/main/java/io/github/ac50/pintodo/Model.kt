package io.github.ac50.pintodo

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ac50.pintodo.core.Board
import io.github.ac50.pintodo.core.EditSession
import io.github.ac50.pintodo.core.EditorValues
import io.github.ac50.pintodo.core.Storage
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.TodoStatus
import io.github.ac50.pintodo.core.add
import io.github.ac50.pintodo.core.closeDays
import io.github.ac50.pintodo.core.delete
import io.github.ac50.pintodo.core.finishEditing
import io.github.ac50.pintodo.core.historyCsv
import io.github.ac50.pintodo.core.isShownAt
import io.github.ac50.pintodo.core.moveDown
import io.github.ac50.pintodo.core.moveUp
import io.github.ac50.pintodo.core.setDaily
import io.github.ac50.pintodo.core.toggle
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The one state of the process. Local changes go through [change], checks through [check]; afterwards every place
 *  that shows the board is refreshed. */
class Model(private val context: Context) {
    private val prefs = context.getSharedPreferences("pintodo", Context.MODE_PRIVATE)
    val storage = Storage(context.filesDir)
    val zone: ZoneId get() = ZoneId.systemDefault()

    var overlayOn by stored("overlayOn", true)
    var ongoingOn by stored("ongoingOn", true)
    var overlayExpanded by stored("overlayExpanded", true)
    var edgeOn by stored("edgeOn", false)
    var overlayX: Int
        get() = prefs.getInt("overlayX", 0)
        set(value) = prefs.edit().putInt("overlayX", value).apply()
    var overlayY: Int
        get() = prefs.getInt("overlayY", 300)
        set(value) = prefs.edit().putInt("overlayY", value).apply()
    var overlayRight: Boolean
        get() = prefs.getBoolean("overlayRight", false)
        set(value) = prefs.edit().putBoolean("overlayRight", value).apply()

    /** All todos and result rows; everything shown is derived from it. */
    var board: Board by mutableStateOf(storage.loadBoard())
        private set

    /** When the board was last checked; what shows is worked out against it. */
    var now: Instant by mutableStateOf(Instant.now())
        private set

    /** The board as the data files hold it: a save writes only the files that differ from it. */
    private var saved: Board = board

    /** The open editors by todo. Only the edit dialog reads them, so typing a letter redraws only the dialog. */
    private val sessions = mutableStateMapOf<UUID, EditSession>()

    /** Runs before every check (5.7 step 1). It must call proceed exactly once, on the main thread.
     *  Until Task 15 it proceeds at once; Task 15 sets it to the sync wait (PreCheckGate). */
    var preCheck: (proceed: () -> Unit) -> Unit = { proceed -> proceed() }

    val rows: List<Todo> get() = board.undone(now, zone) + board.done(now, zone)
    val undone: List<Todo> get() = board.undone(now, zone)
    val headline: String get() = board.headline(now, zone)
    val attention: TodoStatus get() = board.attention(now, zone)

    init {
        check()
    }

    /** preCheck, then: day-closing → alerts → refresh displays → next alarm (5.7). */
    fun check() {
        preCheck { runCheck() }
    }

    private fun runCheck() {
        // Taken after preCheck, which may have waited.
        val time = Instant.now()
        board = board.closeDays(time, zone)
        endHiddenSessions(time)
        save()
        alert(time)
        refresh()
    }

    fun add(title: String) {
        change { b, t -> b.add(UUID.randomUUID(), title, t, zone) }
    }

    fun toggle(id: UUID) {
        change { b, t -> b.toggle(id, t, zone) }
    }

    fun moveUp(id: UUID) {
        change { b, t -> b.moveUp(id, t, zone) }
    }

    fun moveDown(id: UUID) {
        change { b, t -> b.moveDown(id, t, zone) }
    }

    /** Forgets an open session for [id] without committing it, then Board.delete. */
    fun delete(id: UUID) {
        sessions.remove(id)
        change { b, t -> b.delete(id, t) }
    }

    /** Opens a session for a shown todo, or returns the one already open (the activity was recreated). */
    fun beginEditing(id: UUID): EditSession? {
        sessions[id]?.let { return it }
        val todo = board.todo(id)?.takeIf { it.isShownAt(now, zone) } ?: return null
        return EditSession(todo).also { sessions[id] = it }
    }

    /** Snapshot state: the dialog shows while it is not null. */
    fun session(id: UUID): EditSession? = sessions[id]

    /** Only the session changes: no save, no placement (5.5, 5.6). */
    fun updateEditing(id: UUID, left: EditorValues) {
        val session = sessions[id] ?: return
        sessions[id] = session.copy(left = left)
    }

    /** Board.setDaily at once (its own local change), then session = session.afterDailySwitch(record) when the
     *  switch changed 每天必做; a switch to the value it already had leaves the session as it is. */
    fun setDaily(id: UUID, daily: Boolean) {
        val was = board.todo(id)?.isDaily
        change { b, t -> b.setDaily(id, daily, t, zone) }
        if (was == null || was == daily) return
        val session = sessions[id] ?: return
        val todo = board.todo(id) ?: return
        // now is the change's moment: change's alert set it.
        sessions[id] = session.afterDailySwitch(todo, now, zone)
    }

    /** Board.finishEditing with the session's values, then forgets it. No session: nothing. */
    fun endEditing(id: UUID) {
        val session = sessions.remove(id) ?: return
        change { b, t -> b.finishEditing(id, session.opened, session.left, session.dailyToggled, t, zone) }
    }

    /** Ends every open session in one change, so one save (5.6: the app goes to the background or quits). */
    fun endAllEditing() {
        if (sessions.isEmpty()) return
        val ending = sessions.toList()
        sessions.clear()
        change { b, t ->
            ending.fold(b) { acc, (id, s) -> acc.finishEditing(id, s.opened, s.left, s.dailyToggled, t, zone) }
        }
    }

    /** history.csv as of this moment (5.12), generated on each export. */
    fun historyCsv(): String = board.historyCsv(Instant.now(), zone)

    /** A local change (5.7): alerts on the data before it at once, with no day-closing, no preCheck and no waiting;
     *  then applies [body] at one moment, ends the sessions whose row went away, saves and refreshes. */
    private fun change(body: (Board, Instant) -> Board) {
        val time = Instant.now()
        alert(time)
        board = body(board, time)
        endHiddenSessions(time)
        save()
        refresh()
    }

    /** Commits and ends each session whose todo is gone or no longer shown (5.6 "这一行消失了"); a deleted todo
     *  stays deleted. It neither saves nor goes through [change]: its callers save right after. */
    private fun endHiddenSessions(time: Instant) {
        for ((id, session) in sessions.toList()) {
            if (board.todo(id)?.isShownAt(time, zone) == true) continue
            board = board.finishEditing(id, session.opened, session.left, session.dailyToggled, time, zone)
            sessions.remove(id)
        }
    }

    /** Raises the reminders that came due since the last check, and moves the last check and [now] to [time]. */
    private fun alert(time: Instant) {
        val last = Instant.ofEpochMilli(prefs.getLong("lastCheck", time.toEpochMilli()))
        val due = board.alerts(last, time, zone)
        prefs.edit().putLong("lastCheck", time.toEpochMilli()).apply()
        now = time
        if (due.isNotEmpty()) {
            Notifications.showAlert(context, due)
            overlayExpanded = true
        }
    }

    /** Writes the files that differ from [saved]. When a write fails, [saved] stays, so the next save rewrites them. */
    private fun save() {
        if (board == saved) return
        attempt {
            storage.save(board, saved)
            saved = board
        }
    }

    /** Refreshes every display, then sets the next alarm. */
    private fun refresh() {
        Notifications.updateOngoing(context, this)
        OverlayService.sync(context, this)
        TodoWidget.update(context, this)
        CheckReceiver.schedule(context, board.nextAlarm(now, zone))
    }

    private fun attempt(write: () -> Unit) {
        try {
            write()
        } catch (e: IOException) {
            Log.w("PinTodo", "Could not write the data files", e)
            Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    /** A flag kept in the preferences and read as snapshot state; changing it refreshes every display. */
    private fun stored(key: String, default: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        private val state = mutableStateOf(prefs.getBoolean(key, default))

        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            if (value == state.value) return
            state.value = value
            prefs.edit().putBoolean(key, value).apply()
            refresh()
        }
    }
}
