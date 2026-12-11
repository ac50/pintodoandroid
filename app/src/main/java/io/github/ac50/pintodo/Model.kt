package io.github.ac50.pintodo

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ac50.pintodo.core.Stamp
import io.github.ac50.pintodo.core.Storage
import io.github.ac50.pintodo.core.TodoList
import io.github.ac50.pintodo.core.settle
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The one state of the process. Every change goes through [change]; afterwards every place that shows it is refreshed. */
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

    var list by mutableStateOf(storage.load() ?: TodoList(Stamp.day(Instant.now(), zone)))
        private set

    /** When the list was last checked; statuses are worked out against it. */
    var now: Instant by mutableStateOf(Instant.now())
        private set

    init {
        check()
    }

    /** Closes ended days, raises reminders that came due since the last check, and refreshes every display. */
    fun check() {
        advance()
        refresh()
    }

    /** Checks first, so a change never lands in a day that has ended; then applies [body], saves and refreshes. */
    fun change(body: (TodoList) -> TodoList) {
        advance()
        list = body(list)
        attempt { storage.save(list) }
        refresh()
    }

    private fun advance() {
        val time = Instant.now()
        val (settled, lines) = list.settle(time, zone)
        if (settled.day != list.day) {
            list = settled
            attempt {
                storage.appendHistory(lines)
                storage.save(settled)
            }
        }
        val last = Instant.ofEpochMilli(prefs.getLong("lastCheck", time.toEpochMilli()))
        prefs.edit().putLong("lastCheck", time.toEpochMilli()).apply()
        val due = list.alerts(last, time, zone)
        now = time
        if (due.isNotEmpty()) {
            Notifications.showAlert(context, due)
            overlayExpanded = true
        }
    }

    private fun refresh() {
        Notifications.updateOngoing(context, this)
        CheckReceiver.schedule(context, list.nextAlarm(now, zone))
        OverlayService.sync(context, this)
        TodoWidget.update(context, this)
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
