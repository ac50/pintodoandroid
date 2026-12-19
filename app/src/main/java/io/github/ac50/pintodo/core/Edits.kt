package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** The fields an editor shows (5.5): as shown when it opened, or as the user left them. */
data class EditorValues(val title: String, val remindAt: Instant?, val dueAt: Instant?, val urgency: Int, val importance: Int) {
    constructor(todo: Todo) : this(todo.title, todo.remindAt, todo.dueAt, todo.urgency, todo.importance)
}

/** An open editor (5.5, 5.6): the values it showed on opening, the values it shows now, and whether
 *  每天必做 was switched while it was open. */
data class EditSession(val opened: EditorValues, val left: EditorValues, val dailyToggled: Boolean = false) {
    constructor(todo: Todo) : this(EditorValues(todo), EditorValues(todo))

    /** After 每天必做 was switched on the record ([todo] is the record after setDaily at [now]): dailyToggled is set,
     *  and left.remindAt / left.dueAt follow the switch. A time the user left as opened takes [todo]'s value. A time
     *  the user touched stays touched, so the end of the editing still commits it; from daily to one-off it moves
     *  onto today at the clock time the user chose, as the record's own times do (5.5), not onto the date it was
     *  first stored on. opened is unchanged. */
    fun afterDailySwitch(todo: Todo, now: Instant, zone: ZoneId): EditSession {
        fun follow(chosen: Instant?, shown: Instant?, record: Instant?): Instant? = when {
            chosen == shown -> record
            todo.isDaily -> chosen
            else -> todo.copy(isDaily = true).occurrence(chosen, now, zone)
        }
        return copy(
            left = left.copy(
                remindAt = follow(left.remindAt, opened.remindAt, todo.remindAt),
                dueAt = follow(left.dueAt, opened.dueAt, todo.dueAt),
            ),
            dailyToggled = true,
        )
    }
}

/** A new todo from one operation (one stamp for all nine fields), auto-placed (5.6) with the same stamp.
 *  A title that is blank after trimming, or an id already in use, adds nothing. */
fun Board.add(id: UUID, title: String, now: Instant, zone: ZoneId): Board {
    val trimmed = title.trim()
    if (trimmed.isEmpty() || todo(id) != null) return this
    val stamp = nextStamp(now)
    val todo = Todo(
        id = id, title = trimmed, createdAt = WireTime.second(now),
        stamps = TodoField.entries.associateWith { stamp }, pending = TodoField.entries.toSet(),
    )
    val added = copy(todos = todos + todo)
    val (before, after) = slot(todo, added.order(now, zone).filter { it.id != id }, now, zone)
    val placed = added.insert(id, before, after, added.order(now, zone).filter { it.id != id }, stamp)
    return placed.copy(state = placed.state.copy(clock = stamp))
}

/** Trimmed; blank or equal to the current title changes nothing. */
fun Board.rename(id: UUID, title: String, now: Instant): Board {
    val trimmed = title.trim()
    return change(id, now) { todo, stamp ->
        if (trimmed.isEmpty() || trimmed == todo.title) todo else todo.copy(title = trimmed).marked(TodoField.TITLE, stamp)
    }
}

/** The editor's commit (5.5): each of title, remindAt, dueAt, urgency, importance where [left] differs from
 *  [opened] and from the record, all with one stamp. No placement. */
fun Board.commit(id: UUID, opened: EditorValues, left: EditorValues, now: Instant): Board = change(id, now) { todo, stamp ->
    var next = todo
    val title = left.title.trim()
    if (title.isNotEmpty() && title != opened.title.trim() && title != todo.title) {
        next = next.copy(title = title).marked(TodoField.TITLE, stamp)
    }
    val remindAt = left.remindAt?.let(WireTime::minute)
    if (remindAt != opened.remindAt?.let(WireTime::minute) && remindAt != todo.remindAt) {
        next = next.copy(remindAt = remindAt).marked(TodoField.REMIND_AT, stamp)
    }
    val dueAt = left.dueAt?.let(WireTime::minute)
    if (dueAt != opened.dueAt?.let(WireTime::minute) && dueAt != todo.dueAt) {
        next = next.copy(dueAt = dueAt).marked(TodoField.DUE_AT, stamp)
    }
    if (left.urgency != opened.urgency && left.urgency != todo.urgency) {
        next = next.copy(urgency = left.urgency).marked(TodoField.URGENCY, stamp)
    }
    if (left.importance != opened.importance && left.importance != todo.importance) {
        next = next.copy(importance = left.importance).marked(TodoField.IMPORTANCE, stamp)
    }
    next
}

/** The end of an editor (5.6): commit, then place once when urgency, importance, remindAt or dueAt changed
 *  in that commit, or when 每天必做 was switched while it was open ([dailyToggled]). */
fun Board.finishEditing(id: UUID, opened: EditorValues, left: EditorValues, dailyToggled: Boolean, now: Instant, zone: ZoneId): Board {
    val committed = commit(id, opened, left, now)
    val before = todo(id)
    val after = committed.todo(id)
    val ranked = before != null && after != null &&
        (before.urgency != after.urgency || before.importance != after.importance ||
            before.remindAt != after.remindAt || before.dueAt != after.dueAt)
    return if (ranked || dailyToggled) committed.place(id, now, zone) else committed
}

/** 切换"每天必做" (5.5, the three steps). Nothing when [daily] equals isDaily. */
fun Board.setDaily(id: UUID, daily: Boolean, now: Instant, zone: ZoneId): Board = change(id, now) { todo, stamp ->
    if (todo.isDaily == daily) return@change todo
    var next = todo.copy(isDaily = daily).marked(TodoField.IS_DAILY, stamp)
    if (todo.isDaily) {
        // Daily to one-off: the times move onto today.
        val remindAt = todo.occurrence(todo.remindAt, now, zone)
        val dueAt = todo.occurrence(todo.dueAt, now, zone)
        if (remindAt != todo.remindAt) next = next.copy(remindAt = remindAt).marked(TodoField.REMIND_AT, stamp)
        if (dueAt != todo.dueAt) next = next.copy(dueAt = dueAt).marked(TodoField.DUE_AT, stamp)
    }
    // The one field written whether or not it changed.
    val completed = todo.completedAt?.takeIf { Stamp.day(it, zone) == Stamp.day(now, zone) }
    next.copy(completedAt = completed).marked(TodoField.COMPLETED_AT, stamp)
}

/** deletedAt = now, whole seconds; nothing when already deleted. */
fun Board.delete(id: UUID, now: Instant): Board = change(id, now) { todo, stamp ->
    if (todo.deletedAt != null) todo else todo.copy(deletedAt = WireTime.second(now)).marked(TodoField.DELETED_AT, stamp)
}

/** Runs [edit] on one todo with this operation's single stamp; when it returns a different todo, stores it
 *  and sets state.clock to the stamp. Nothing changes for an unknown id or an unchanged todo. */
private fun Board.change(id: UUID, now: Instant, edit: (Todo, Long) -> Todo): Board {
    val todo = todo(id) ?: return this
    val stamp = nextStamp(now)
    val edited = edit(todo, stamp)
    if (edited == todo) return this
    return copy(todos = todos.map { if (it.id == id) edited else it }, state = state.copy(clock = stamp))
}
