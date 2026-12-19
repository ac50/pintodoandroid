package io.github.ac50.pintodo

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.ac50.pintodo.core.Csv
import io.github.ac50.pintodo.ui.EditDialog
import io.github.ac50.pintodo.ui.PinTodoTheme
import io.github.ac50.pintodo.ui.SyncDialog
import io.github.ac50.pintodo.ui.TodoRows
import java.io.IOException
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var canOverlay by mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // The id of the todo being edited, kept when the activity is recreated.
            var editing by rememberSaveable { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (savedInstanceState == null && !granted) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            PinTodoTheme {
                Surface {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        TitleRow()
                        if (model.overlayOn && !canOverlay) {
                            Text(
                                "悬浮窗需要授权 · 去授权",
                                Modifier.fillMaxWidth().clickable {
                                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                                }.padding(16.dp),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TodoRows(model, Modifier.weight(1f)) { model.beginEditing(it.id)?.let { _ -> editing = it.id.toString() } }
                        val id = editing?.let(UUID::fromString)
                        val session = id?.let(model::session)
                        val todo = id?.let { model.board.todo(it) }
                        if (session != null && todo != null) EditDialog(model, todo, session) { editing = null }
                        // The session ended in the model (its row went away, the app left the screen), or the
                        // process was recreated without it: the dialog goes too.
                        LaunchedEffect(editing, session == null) { if (session == null) editing = null }
                        var draft by rememberSaveable { mutableStateOf("") }
                        OutlinedTextField(
                            draft,
                            { draft = it },
                            Modifier.fillMaxWidth().padding(12.dp),
                            placeholder = { Text("添加待办…") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                model.add(draft)
                                draft = ""
                            }),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun TitleRow() {
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri != null) {
                try {
                    val out = contentResolver.openOutputStream(uri) ?: throw IOException("no stream")
                    // Generated again as of this moment (5.12): what is written is never older than the tap.
                    out.use { it.write(model.historyCsv().toByteArray(Charsets.UTF_8)) }
                } catch (e: IOException) {
                    Toast.makeText(this, "导出失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
        var open by remember { mutableStateOf(false) }
        var syncing by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PinTodo", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Box {
                TextButton({ open = true }) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
                DropdownMenu(open, { open = false }) {
                    DropdownMenuItem(
                        { Text("悬浮窗") },
                        {
                            model.overlayOn = !model.overlayOn
                            if (model.overlayOn) enableNotifications()
                        },
                        trailingIcon = { Checkbox(model.overlayOn, null) },
                    )
                    DropdownMenuItem(
                        { Text("贴边收起") },
                        {
                            model.edgeOn = !model.edgeOn
                            model.overlayExpanded = !model.edgeOn
                        },
                        trailingIcon = { Checkbox(model.edgeOn, null) },
                    )
                    DropdownMenuItem(
                        { Text("常驻通知") },
                        {
                            model.ongoingOn = !model.ongoingOn
                            if (model.ongoingOn) enableNotifications()
                        },
                        trailingIcon = { Checkbox(model.ongoingOn, null) },
                    )
                    DropdownMenuItem({ Text("同步…") }, {
                        open = false
                        syncing = true
                    })
                    DropdownMenuItem({ Text("导出记录…") }, {
                        open = false
                        if (model.historyCsv() == "\uFEFF" + Csv.HEADER + "\n") {
                            Toast.makeText(this@MainActivity, "还没有记录", Toast.LENGTH_SHORT).show()
                        } else {
                            export.launch("PinTodo-history.csv")
                        }
                    })
                }
            }
        }
        if (syncing) SyncDialog(model) { syncing = false }
    }

    /** When notifications are off, asks for them again if the system still shows the request, else opens their settings. */
    private fun enableNotifications() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        when {
            getSystemService(NotificationManager::class.java).areNotificationsEnabled() -> {}
            shouldShowRequestPermissionRationale(permission) -> askNotifications.launch(permission)
            else -> startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    override fun onResume() {
        super.onResume()
        canOverlay = Settings.canDrawOverlays(this)
        model.check()
    }

    override fun onStop() {
        super.onStop()
        // Leaving the screen ends the editing (5.6); turning the screen does not.
        if (!isChangingConfigurations) model.endAllEditing()
    }
}
