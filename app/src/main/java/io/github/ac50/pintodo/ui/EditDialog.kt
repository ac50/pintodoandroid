package io.github.ac50.pintodo.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    val context = LocalContext.current
    var draft by remember(todo.id) { mutableStateOf(todo.title) }
    fun close() {
        model.change { it.rename(todo.id, draft) }
        onClose()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("编辑") },
        text = {
            Column {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true)
                CheckRow("每天必做", todo.isDaily) { v -> model.change { it.update(todo.withDaily(v, Instant.now(), model.zone)) } }
                for ((label, time, set) in listOf(
                    Triple<String, Instant?, (Todo, Instant?) -> Todo>("提醒时间", todo.remindAt, { t, v -> t.copy(remindAt = v) }),
                    Triple<String, Instant?, (Todo, Instant?) -> Todo>("最晚完成", todo.dueAt, { t, v -> t.copy(dueAt = v) }),
                )) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CheckRow(label, time != null, Modifier.weight(1f)) { v ->
                            val value = if (v) Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES) else null
                            model.change { it.update(set(todo, value)) }
                        }
                        if (time != null) {
                            val pattern = if (todo.isDaily) "HH:mm" else "MM-dd HH:mm"
                            TextButton({
                                pickTime(context, time, !todo.isDaily, model.zone) { picked -> model.change { it.update(set(todo, picked)) } }
                            }) { Text(Stamp.format(time, pattern, model.zone)) }
                        }
                    }
                }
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
private fun CheckRow(label: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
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
