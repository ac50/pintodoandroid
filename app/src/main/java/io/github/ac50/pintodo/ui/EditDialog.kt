package io.github.ac50.pintodo.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import io.github.ac50.pintodo.Model
import io.github.ac50.pintodo.core.Stamp
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.withDaily
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Edits [todo]: the checks and times apply at once, the title when the dialog is closed or "完成" is tapped. */
@Composable
fun EditDialog(model: Model, todo: Todo, onClose: () -> Unit) {
    var draft by rememberSaveable(todo.id) { mutableStateOf(todo.title) }
    fun close() {
        model.change { it.rename(todo.id, draft) }
        onClose()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("编辑") },
        text = {
            Column {
                OutlinedTextField(
                    draft,
                    { draft = it },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { close() }),
                )
                CheckRow("每天必做", todo.isDaily) { v ->
                    model.change { it.edit(todo.id) { cur -> cur.withDaily(v, Instant.now(), model.zone) } }
                }
                TimeRow(model, todo, "提醒时间", todo.remindAt) { cur, v -> cur.copy(remindAt = v) }
                TimeRow(model, todo, "最晚完成", todo.dueAt) { cur, v -> cur.copy(dueAt = v) }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ model.change { it.moveUndone(todo.id, -1) } }, enabled = !todo.isDone) { Text("上移") }
                TextButton({ model.change { it.moveUndone(todo.id, 1) } }, enabled = !todo.isDone) { Text("下移") }
                TextButton({
                    model.change { it.remove(todo.id) }
                    onClose()
                }) { Text("删除") }
                TextButton(::close) { Text("完成") }
            }
        },
    )
}

@Composable
private fun TimeRow(model: Model, todo: Todo, label: String, time: Instant?, set: (Todo, Instant?) -> Todo) {
    val context = LocalContext.current
    fun setTime(value: Instant?) = model.change { it.edit(todo.id) { cur -> set(cur, value) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CheckRow(label, time != null, Modifier.weight(1f)) { v ->
            setTime(if (v) Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES) else null)
        }
        if (time != null) {
            TextButton({ pickTime(context, time, !todo.isDaily, model.zone, ::setTime) }) {
                Text(Stamp.format(time, if (todo.isDaily) "HH:mm" else "MM-dd HH:mm", model.zone))
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.minimumInteractiveComponentSize())
        Text(label)
    }
}

/** Asks for a time with the system's pickers: a date first when [withDate], then the time of day (24-hour). */
fun pickTime(context: Context, initial: Instant, withDate: Boolean, zone: ZoneId, onPicked: (Instant) -> Unit) {
    val start = initial.atZone(zone)
    fun askTime(date: java.time.LocalDate) = TimePickerDialog(context, { _, hour, minute ->
        onPicked(date.atTime(hour, minute).atZone(zone).toInstant())
    }, start.hour, start.minute, true).show()
    if (withDate) {
        DatePickerDialog(context, { _, y, m, d -> askTime(java.time.LocalDate.of(y, m + 1, d)) },
            start.year, start.monthValue - 1, start.dayOfMonth).show()
    } else {
        askTime(start.toLocalDate())
    }
}
