package io.github.ac50.pintodo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.ac50.pintodo.Model
import io.github.ac50.pintodo.core.SyncSettings

/** The 同步… dialog (5.11): exactly 服务器, 口令, 开启同步 and the status line. The two fields are drafts; they reach
 *  model.updateSyncSettings only on 完成, dismiss, the keyboard's done key and a flip of the switch, never per key
 *  (a changed address or token restarts the sync position, 5.9). */
@Composable
fun SyncDialog(model: Model, onClose: () -> Unit) {
    var server by rememberSaveable { mutableStateOf(model.syncSettings.server) }
    var token by rememberSaveable { mutableStateOf(model.syncSettings.token) }

    fun commit(enabled: Boolean) {
        val settings = SyncSettings(enabled, server, token)
        model.updateSyncSettings(settings)
        // The fields show what was stored, without the surrounding blanks.
        server = settings.server
        token = settings.token
    }

    fun close() {
        commit(model.syncSettings.enabled)
        onClose()
    }

    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("同步") },
        text = {
            Column {
                OutlinedTextField(
                    server,
                    { server = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("服务器") },
                    placeholder = { Text("https://todo.example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit(model.syncSettings.enabled) }),
                )
                OutlinedTextField(
                    token,
                    { token = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("口令") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit(model.syncSettings.enabled) }),
                )
                CheckRow("开启同步", model.syncSettings.enabled) { commit(it) }
                Text(model.syncStatus, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(::close) { Text("完成") } },
    )
}
