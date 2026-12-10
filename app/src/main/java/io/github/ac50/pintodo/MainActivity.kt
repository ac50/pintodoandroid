package io.github.ac50.pintodo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.ac50.pintodo.ui.PinTodoTheme
import io.github.ac50.pintodo.ui.TodoRows

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(Unit) {
                val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (savedInstanceState == null && !granted) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            PinTodoTheme {
                Surface {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Text("PinTodo", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                        TodoRows(model, Modifier.weight(1f))
                        var draft by rememberSaveable { mutableStateOf("") }
                        OutlinedTextField(
                            draft,
                            { draft = it },
                            Modifier.fillMaxWidth().padding(12.dp),
                            placeholder = { Text("添加待办…") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                model.change { it.add(draft) }
                                draft = ""
                            }),
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.check()
    }
}
