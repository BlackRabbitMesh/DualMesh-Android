package com.dualmesh.hub

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun ContactSettings(node: MeshNode, model: MeshViewModel, close: () -> Unit) {
    var alias by remember { mutableStateOf(node.data.optString("alias")) }
    var hidden by remember { mutableStateOf(node.data.optInt("hidden") != 0) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text("Contact settings") }, text = {
        Column {
            OutlinedTextField(alias, { alias = it }, label = { Text("Alias") }, singleLine = true)
            PreferenceSwitch("Hide from new conversation picker", hidden) { hidden = it }
        }
    }, confirmButton = {
        TextButton(enabled = !saving && node.key.matches(Regex("[0-9a-f]{64}")), onClick = {
            saving = true
            model.write("/api/contacts/${node.radio.label}/${node.key}",
                JSONObject().put("alias", alias.trim()).put("hidden", hidden)) {
                model.refresh()
                close()
            }.invokeOnCompletion { saving = false }
        }) { Text("Save") }
    }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
private fun PreferenceSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change)
    }
}

@Composable
internal fun DiscoveryPage(model: MeshViewModel, origin: String, network: String) {
    var radio by remember(origin) { mutableStateOf(if (network == "Philly") Radio.Philly else Radio.USA) }
    key(origin, radio) { DiscoveryNetwork(model, radio) { radio = it } }
}

@Composable
private fun DiscoveryNetwork(model: MeshViewModel, radio: Radio, choose: (Radio) -> Unit) {
    val path = "/api/discovery/${radio.label}"
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var search by remember { mutableStateOf("") }
    var candidate by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun reload() = model.load(path) { data = it }
    LaunchedEffect(path) { reload().join() }
    val channels = data?.optJSONArray("channels").objects()
    val matches = channels.filter { it.optString("name").contains(search.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize()) {
        Segments(Radio.entries.map { it.label }, radio.label) { label -> choose(Radio.entries.first { it.label == label }) }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(search, { search = it }, label = { Text("Search heard channels") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { reload() }) { Text("Refresh discovery") }
                if (matches.isEmpty()) Text(if (data == null) "Waiting for discovery data" else "No matching channels")
            }
            items(matches, key = { it.optString("name") }) { channel ->
                SettingRow(channel.optString("name"), "${channel.optInt("messages")} messages") { selected = channel }
            }
            item {
                Group("Listening candidates") {
                    val names = data?.optJSONArray("candidates")
                    Text(if (names == null || names.length() == 0) "No candidates reported"
                        else (0 until names.length()).joinToString(", ") { names.optString(it) }, Modifier.padding(8.dp))
                    OutlinedTextField(candidate, { candidate = it }, label = { Text("#channel") }, singleLine = true)
                    TextButton(enabled = !saving && candidate.trim().let { it.startsWith("#") && it.length > 1 }, onClick = {
                        saving = true
                        model.write(path, JSONObject().put("name", candidate.trim())) {
                            candidate = ""
                            reload()
                        }.invokeOnCompletion { saving = false }
                    }) { Text("Add and reprocess") }
                }
            }
        }
    }
    selected?.let { channel ->
        key(channel.optString("name")) {
            DiscoveredChannel(model, radio, path, channel) {
                selected = null
                reload()
            }
        }
    }
}

@Composable
private fun DiscoveredChannel(model: MeshViewModel, radio: Radio, path: String, channel: JSONObject, close: () -> Unit) {
    val name = channel.optString("name")
    var pinned by remember { mutableStateOf(channel.optInt("pinned") != 0) }
    var muted by remember { mutableStateOf(channel.optInt("muted") != 0) }
    var emptySlot by remember { mutableStateOf<Int?>(null) }
    var command by remember { mutableStateOf<Long?>(null) }
    var commandState by remember { mutableStateOf("") }
    val radioPath = "/api/radio/${radio.label}"
    LaunchedEffect(command) {
        val id = command ?: return@LaunchedEffect
        while (true) {
            model.load(radioPath) { snapshot ->
                snapshot.optJSONArray("commands").objects().firstOrNull { it.optLong("id") == id }
                    ?.let { commandState = it.optString("state") }
            }.join()
            if (commandState !in listOf("Queued", "queued", "pending", "running")) break
            kotlinx.coroutines.delay(4000)
        }
    }
    var history by remember { mutableStateOf<List<JSONObject>?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(path, name) {
        model.load("$path/messages?channel=${Uri.encode(name)}") { history = it.optJSONArray("messages").objects() }.join()
    }
    AlertDialog(onDismissRequest = close, title = { Text("${radio.label} · $name") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    PreferenceSwitch("Pin channel", pinned) { pinned = it }
                    PreferenceSwitch("Mute notifications", muted) { muted = it }
                    if (name.startsWith("#") && command == null) {
                        val slot = emptySlot
                        if (slot == null) TextButton(onClick = {
                            model.load(radioPath) { snapshot ->
                                emptySlot = snapshot.optJSONArray("channels").objects()
                                    .firstOrNull { it.optInt("slot", -1) in 1..7 && it.optString("name", "?").isEmpty() }
                                    ?.optInt("slot")
                                if (emptySlot == null) model.fail("The Pi has not confirmed an empty slot.")
                            }
                        }) { Text("Find an empty radio slot") }
                        else TextButton(enabled = !saving, onClick = {
                            saving = true
                            model.write(radioPath, JSONObject().put("action", "channel").put("confirm", true)
                                .put("slot", slot).put("name", name).put("secret", "").put("require_empty", true)) {
                                commandState = "Queued"
                                command = it.optLong("id")
                            }.invokeOnCompletion { saving = false }
                        }) { Text("Configure ${radio.label} slot $slot") }
                    }
                    if (command != null) Text("Radio command #$command · $commandState")
                    Text(when {
                        history == null -> "Waiting for message history"
                        history.isNullOrEmpty() -> "No retained messages"
                        else -> "Retained messages"
                    })
                }
                items(history.orEmpty()) { Text(it.optString("body"), Modifier.padding(vertical = 6.dp)) }
            }
        }, confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                model.write(path, JSONObject().put("action", "preferences").put("name", name)
                    .put("pinned", pinned).put("muted", muted)) { close() }
                    .invokeOnCompletion { saving = false }
            }) { Text("Save") }
        }, dismissButton = { TextButton(onClick = close) { Text("Close") } })
}
