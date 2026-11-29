@file:JvmName("ComposeTerminal")

package com.dualmesh.hub

import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

fun install(activity: TerminalActivity, terminal: WebView, dark: Boolean, status: State<String>) {
    activity.enableEdgeToEdge()
    activity.setContent {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.systemBarsPadding().imePadding()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { activity.finish() }) { Icon(Icons.Default.ArrowBack, "Back") }
                        Text("Pi terminal", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = activity::connectDialog) { Icon(Icons.Default.Add, "New SSH connection") }
                        TextButton(onClick = activity::savedConnections) { Text("Saved") }
                        TextButton(onClick = activity::sessions) { Text("Sessions") }
                    }
                    Text(status.value, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                    AndroidView(factory = { terminal }, modifier = Modifier.weight(1f).fillMaxWidth())
                    var command by remember { mutableStateOf("") }
                    val focus = LocalFocusManager.current
                    val runCommand: () -> Unit = {
                        if (activity.submitCommand(command)) {
                            command = ""
                            focus.clearFocus()
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(command, { command = it }, label = { Text("SSH command") },
                            singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { runCommand() }))
                        TextButton(onClick = runCommand) { Text("Run") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Esc", "Tab", "Enter", "Ctrl", "Ctrl+C", "Ctrl+X", "Ctrl+O",
                            "↑", "↓", "←", "→", "Copy", "Paste", "Tools", "Authorize paired SSH").forEach { key ->
                            TextButton(onClick = { activity.shortcut(key) }) { Text(key) }
                        }
                    }
                }
            }
        }
    }
}
