package io.github.ac50.pintodo.ui

import android.app.DatePickerDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.ac50.pintodo.Model
import io.github.ac50.pintodo.core.EditSession
import io.github.ac50.pintodo.core.EditorValues
import io.github.ac50.pintodo.core.Stamp
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.isDoneAt
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Edits [todo] in [session] (5.5, 5.6): title, times and the two levels change only the session and are committed
 *  once when the editing ends; 每天必做, 上移, 下移 and 删除 take effect at once. */
@Composable
fun EditDialog(model: Model, todo: Todo, session: EditSession, onClose: () -> Unit) {
    fun left(values: EditorValues) = model.updateEditing(todo.id, values)
    fun close() {
        model.endEditing(todo.id)
        onClose()
    }
    // Only undone todos can be moved (5.6).
    val movable = !todo.isDoneAt(model.now, model.zone)
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("编辑") },
        text = {
            Column {
                OutlinedTextField(
                    session.left.title,
                    { left(session.left.copy(title = it)) },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { close() }),
                )
                CheckRow("每天必做", todo.isDaily) { model.setDaily(todo.id, it) }
                TimeRow(model, todo, "提醒时间", session.left.remindAt) { left(session.left.copy(remindAt = it)) }
                TimeRow(model, todo, "最晚完成", session.left.dueAt) { left(session.left.copy(dueAt = it)) }
                LevelRow("紧急", session.left.urgency) { left(session.left.copy(urgency = it)) }
                LevelRow("重要", session.left.importance) { left(session.left.copy(importance = it)) }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ model.moveUp(todo.id) }, enabled = movable) { Text("上移") }
                TextButton({ model.moveDown(todo.id) }, enabled = movable) { Text("下移") }
                TextButton({
                    model.delete(todo.id)
                    onClose()
                }) { Text("删除") }
                TextButton(::close) { Text("完成") }
            }
        },
    )
}

/** One of the session's times: checking it sets an hour from now, a tap on the time picks another. Shown as the
 *  record's 每天必做 says: a time of day, or a date and time. */
@Composable
private fun TimeRow(model: Model, todo: Todo, label: String, time: Instant?, onChange: (Instant?) -> Unit) {
    val context = LocalContext.current
    // The system picker lives outside the editor; it closes with it, so a pick never lands after the session ended
    // (and a turn of the screen leaks no window).
    var picker by remember { mutableStateOf<Dialog?>(null) }
    DisposableEffect(Unit) { onDispose { picker?.dismiss() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CheckRow(label, time != null, Modifier.weight(1f)) { v ->
            onChange(if (v) Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES) else null)
        }
        if (time != null) {
            TextButton({ pickTime(context, time, !todo.isDaily, model.zone, { picker = it }, onChange) }) {
                Text(Stamp.format(time, if (todo.isDaily) "HH:mm" else "MM-dd HH:mm", model.zone))
            }
        }
    }
}

@Composable
private fun LevelRow(label: String, level: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f).padding(start = 12.dp)) {
            listOf("低", "中", "高").forEachIndexed { index, text ->
                SegmentedButton(level == index + 1, { onChange(index + 1) }, SegmentedButtonDefaults.itemShape(index, 3)) { Text(text) }
            }
        }
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.minimumInteractiveComponentSize())
        Text(label)
    }
}

/** Asks for a time with the system's pickers: a date first when [withDate], then the time of day (24-hour).
 *  [shown] gets each picker as it opens, so the caller can close it. */
fun pickTime(context: Context, initial: Instant, withDate: Boolean, zone: ZoneId, shown: (Dialog) -> Unit, onPicked: (Instant) -> Unit) {
    val start = initial.atZone(zone)
    fun present(dialog: Dialog) {
        dialog.show()
        shown(dialog)
    }
    fun askTime(date: java.time.LocalDate) = present(TimePickerDialog(context, { _, hour, minute ->
        onPicked(date.atTime(hour, minute).atZone(zone).toInstant())
    }, start.hour, start.minute, true))
    if (withDate) {
        present(DatePickerDialog(context, { _, y, m, d -> askTime(java.time.LocalDate.of(y, m + 1, d)) },
            start.year, start.monthValue - 1, start.dayOfMonth))
    } else {
        askTime(start.toLocalDate())
    }
}
