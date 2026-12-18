package io.github.ac50.pintodo.ui

import androidx.annotation.ColorRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ac50.pintodo.Model
import io.github.ac50.pintodo.R
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.TodoStatus
import io.github.ac50.pintodo.core.isDoneAt
import io.github.ac50.pintodo.core.status
import io.github.ac50.pintodo.core.timeLabel

/** Material 3 in the system's dynamic colours, light or dark as the system is. */
@Composable
fun PinTodoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        content = content,
    )
}

@ColorRes
fun statusColor(status: TodoStatus): Int = when (status) {
    TodoStatus.NORMAL -> R.color.todo_normal
    TodoStatus.REMINDING -> R.color.todo_reminding
    TodoStatus.OVERDUE -> R.color.todo_overdue
    TodoStatus.DONE -> R.color.todo_done
}

/** The list the app and the overlay share: undone todos, then done ones. With [onOpen], tapping a row outside its circle opens it. */
@Composable
fun TodoRows(model: Model, modifier: Modifier = Modifier, onOpen: ((Todo) -> Unit)? = null) {
    LazyColumn(modifier) {
        // No keys: a ticked row moves, and a keyed list would scroll after it.
        items(model.rows) { TodoRow(model, it, onOpen) }
    }
}

@Composable
private fun TodoRow(model: Model, todo: Todo, onOpen: ((Todo) -> Unit)?) {
    val done = todo.isDoneAt(model.now, model.zone)
    CompositionLocalProvider(LocalContentColor provides colorResource(statusColor(todo.status(model.now, model.zone)))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clickable { model.toggle(todo.id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (done) "✓" else "○")
            }
            Row(
                Modifier
                    .weight(1f)
                    .then(if (onOpen == null) Modifier else Modifier.clickable { onOpen(todo) })
                    .padding(top = 8.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        todo.title,
                        Modifier.weight(1f, fill = false),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                    )
                    if (todo.isDaily) Text(" ↻")
                }
                todo.timeLabel(model.now, model.zone)?.let { Text(it, Modifier.padding(start = 8.dp)) }
            }
        }
    }
}
