package com.dualmesh.hub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ChannelsPage(model: MeshViewModel, radio: Radio) {
    val path = "/api/radio/${radio.label}"
    var data by remember(radio) { mutableStateOf(JSONObject()) }
    var edit by remember(radio) { mutableStateOf<JSONObject?>(null) }
    var queued by remember(radio) { mutableStateOf(0L) }
    LaunchedEffect(radio) { while (true) { model.load(path) { data = it }.join(); delay(4_000) } }
    val status = data.optJSONArray("commands").objects().firstOrNull { it.optLong("id") == queued }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item { Text("${radio.label} channel slots", style = MaterialTheme.typography.titleMedium) }
        if (queued > 0) item { SettingRow("Changes", status?.optString("state") ?: "Queued") }
        items(data.optJSONArray("channels").objects(), key = { it.optInt("slot") }) { slot ->
            val index = slot.optInt("slot")
            val name = slot.optString("name")
            SettingRow(if (name.isBlank()) "Empty slot $index" else name, "Slot $index",
                if (index == 0) null else ({ edit = slot }))
        }
    }
    edit?.let { slot ->
        var name by remember(slot) { mutableStateOf(slot.optString("name")) }
        var key by remember(slot) { mutableStateOf("") }
        val index = slot.optInt("slot")
        AlertDialog(onDismissRequest = { edit = null }, title = { Text("${radio.label} · Slot $index") },
            text = { Column {
                Text("Changes apply to this radio only.")
                OutlinedTextField(name, { name = it }, label = { Text("Channel name or #hashtag") }, singleLine = true)
                if (!name.startsWith("#")) OutlinedTextField(key, { key = it }, label = { Text("32 hexadecimal digits") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
            } }, confirmButton = { TextButton(onClick = {
                model.write(path, JSONObject().put("action", "channel").put("confirm", true)
                    .put("slot", index).put("name", name.trim()).put("secret", if (name.startsWith("#")) "" else key.trim())
                    .put("require_empty", slot.optString("name").isEmpty())) { queued = it.optLong("id"); edit = null }
            }) { Text("Apply on ${radio.label}") } }, dismissButton = {
                Row {
                    if (slot.optString("name").isNotEmpty()) TextButton(onClick = {
                        model.write(path, JSONObject().put("action", "remove_channel").put("confirm", true).put("slot", index)) {
                            queued = it.optLong("id"); edit = null
                        }
                    }) { Text("Remove") }
                    TextButton(onClick = { edit = null }) { Text("Cancel") }
                }
            })
    }
}

@Composable
internal fun BotsPage(model: MeshViewModel, radio: Radio) {
    val path = "/api/rules/${radio.label}"
    var rules by remember(radio) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var activity by remember(radio) { mutableStateOf<JSONObject?>(null) }
    var channels by remember(radio) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var library by remember(radio) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var editing by remember(radio) { mutableStateOf<JSONObject?>(null) }
    var busy by remember(radio) { mutableStateOf(false) }
    var policy by remember(radio) { mutableStateOf<JSONObject?>(null) }
    var remove by remember(radio) { mutableStateOf(false) }
    fun load() {
        model.load(path) { rules = it.optJSONArray("rules").objects() }
        model.load("/api/bot-activity/${radio.label}") { activity = it }
        model.load("/api/radio/${radio.label}") { channels = it.optJSONArray("channels").objects() }
        model.load("/api/bot-library") { library = it.optJSONArray("templates").objects() }
    }
    LaunchedEffect(radio) { load() }
    fun save(changed: List<JSONObject>) {
        val array = JSONArray()
        changed.forEach { r ->
            array.put(JSONObject().put("trigger", r.optString("trigger")).put("reply", r.optString("reply"))
                .put("enabled", r.optBoolean("enabled", r.optInt("enabled") == 1))
                .put("channel", r.opt("channel") ?: JSONObject.NULL))
        }
        busy = true
        model.write(path, JSONObject().put("rules", array)) { editing = null; load() }.invokeOnCompletion { busy = false }
    }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item {
            Text("${radio.label} automation", style = MaterialTheme.typography.titleMedium)
            SettingRow("Response limits", "Cooldown, reply limit and private replies") {
                model.load("/api/bot-policy/${radio.label}") { policy = it }
            }
        }
        items(rules, key = { it.optString("trigger") }) { rule ->
            ListItem(headlineContent = { Text(rule.optString("trigger")) }, supportingContent = {
                Text(rule.optInt("channel", -1).let { slot ->
                    channels.firstOrNull { it.optInt("slot") == slot }?.optString("name") ?: if (slot < 0) "Any channel" else "Slot $slot"
                })
            }, modifier = Modifier.clickable { editing = rule }, trailingContent = {
                Switch(rule.optInt("enabled") == 1, enabled = !busy, onCheckedChange = { enabled ->
                    save(rules.map { if (it === rule) JSONObject(it.toString()).put("enabled", enabled) else it })
                })
            })
        }
        item { TextButton(onClick = { editing = JSONObject() }) { Text("Add custom rule") } }
        item { Text("Templates", Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium) }
        items(library.filter { it.optBoolean("available") && it.optString("id") != "custom" }) { template ->
            val id = template.optString("id")
            SettingRow("!$id", "Install disabled template") {
                model.write("/api/bot-library/${radio.label}", JSONObject().put("id", id).put("trigger", "!$id")) { load() }
            }
        }
        item { Text("Recent activity", Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium) }
        items(activity?.optJSONArray("recent").objects()) { event ->
            SettingRow(event.optString("trigger"), event.optString("status"))
        }
    }
    policy?.let { snapshot ->
        var cooldown by remember(snapshot) { mutableStateOf(snapshot.optInt("cooldown").toString()) }
        var burst by remember(snapshot) { mutableStateOf(snapshot.optInt("burst").toString()) }
        var direct by remember(snapshot) { mutableStateOf(snapshot.optBoolean("direct")) }
        AlertDialog(onDismissRequest = { policy = null }, title = { Text("${radio.label} bot response limits") }, text = {
            Column {
                OutlinedTextField(cooldown, { cooldown = it }, label = { Text("Cooldown (30–600 seconds)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                OutlinedTextField(burst, { burst = it }, label = { Text("Replies per 10 minutes (1–8)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow direct replies", Modifier.weight(1f))
                    Switch(direct, { direct = it })
                }
            }
        }, confirmButton = { TextButton(onClick = {
            val seconds = cooldown.trim().toIntOrNull()
            val count = burst.trim().toIntOrNull()
            if (seconds == null || seconds !in 30..600 || count == null || count !in 1..8)
                model.fail("Enter 30–600 seconds and 1–8 replies.")
            else model.write("/api/bot-policy/${radio.label}", JSONObject().put("cooldown", seconds)
                .put("burst", count).put("direct", direct)) { policy = null }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { policy = null }) { Text("Cancel") } })
    }
    editing?.let { original ->
        var trigger by remember(original) { mutableStateOf(original.optString("trigger")) }
        var reply by remember(original) { mutableStateOf(original.optString("reply")) }
        var slot by remember(original) { mutableIntStateOf(original.optInt("channel", -1)) }
        var options by remember(original) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Bot rule") }, text = { Column {
            OutlinedTextField(trigger, { trigger = it }, label = { Text("Command, e.g. !hello") }, singleLine = true)
            OutlinedTextField(reply, { reply = it }, label = { Text("Reply") })
            Box {
                TextButton(onClick = { options = true }) { Text(if (slot < 0) "Any channel" else channels.firstOrNull {
                    it.optInt("slot") == slot
                }?.optString("name") ?: "Slot $slot") }
                DropdownMenu(options, { options = false }) {
                    DropdownMenuItem(text = { Text("Any channel") }, onClick = { slot = -1; options = false })
                    channels.filter { it.optString("name").isNotEmpty() }.forEach { channel ->
                        DropdownMenuItem(text = { Text(channel.optString("name")) }, onClick = {
                            slot = channel.optInt("slot"); options = false
                        })
                    }
                }
            }
        } }, confirmButton = { TextButton(enabled = !busy, onClick = {
            val edited = JSONObject().put("trigger", trigger).put("reply", reply).put("enabled", original.optInt("enabled") == 1)
                .put("channel", if (slot < 0) JSONObject.NULL else slot)
            save(rules.filter { it !== original } + edited)
        }) { Text("Save") } }, dismissButton = {
            Row {
                if (original.has("trigger")) TextButton(enabled = !busy, onClick = { remove = true }) { Text("Delete rule") }
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            }
        })
        if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text("Delete ${original.optString("trigger")}?") },
            confirmButton = { TextButton(onClick = { remove = false; save(rules.filter { it !== original }) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { remove = false }) { Text("Cancel") } })
    }
}

@Composable
internal fun RepeaterPage(model: MeshViewModel, node: MeshNode, origin: String) {
    val path = "/api/repeater/${node.radio.label}"
    val context = LocalContext.current
    val vault = remember { PiCredentials(context.getSharedPreferences("repeater_credentials", 0)) }
    val vaultKey = "repeater:$origin|${node.radio.label}|${node.key}"
    var password by remember(vaultKey) { mutableStateOf("") }
    var login by remember(vaultKey) { mutableStateOf(false) }
    var keep by remember(vaultKey) { mutableStateOf(false) }
    var tab by remember(vaultKey) { mutableStateOf("Network") }
    var command by remember(vaultKey) { mutableStateOf("") }
    var approval by remember(vaultKey) { mutableStateOf<String?>(null) }
    var response by remember(vaultKey) { mutableStateOf<JSONObject?>(null) }
    var history by remember(vaultKey) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var job by remember(vaultKey) { mutableLongStateOf(0L) }
    var radioEdit by remember(vaultKey) { mutableStateOf(false) }
    var radioReading by remember(vaultKey) { mutableStateOf(JSONObject()) }
    LaunchedEffect(vaultKey) {
        keep = vault.has(vaultKey)
        password = runCatching { vault.load(vaultKey) }.getOrDefault("")
    }
    LaunchedEffect(job) {
        if (job > 0) repeat(30) {
            model.load("$path/$job") {
                response = it
                it.optJSONObject("result")?.optJSONObject("radio")?.let { reading -> radioReading = reading }
                if (it.optString("state") !in listOf("queued", "running")) job = 0
            }.join()
            delay(2_000)
        }
    }
    fun send(text: String, confirmed: Boolean = false) {
        if (password.isBlank() && !text.startsWith("route ")) {
            login = true
            return
        }
        model.write(path, JSONObject().put("key", node.key).put("password", password).put("command", text)
            .put("confirm", confirmed)) { response = it; job = it.optLong("id") }
    }
    if (radioEdit) {
        androidx.activity.compose.BackHandler { radioEdit = false }
        RadioSettingsPage(model, node.radio, radioReading, remoteSubmit = { settings ->
            val rf = listOf("freq", "bw", "sf", "cr").joinToString(",") { settings.optString(it) }
            val duration = settings.optInt("duration")
            val text = if (duration > 0) "tempradio $rf,$duration" else "set radio $rf"
            radioEdit = false
            send(text, true)
        }, advanced = { radioEdit = false })
        return
    }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item { Group("${node.radio.label} · ${node.name}") {
            SettingRow("Public key", node.key)
            SettingRow("Signal", node.data.field("observed_snr", " dB"))
            SettingRow("Repeater session", if (password.isBlank()) "Sign in as guest or administrator" else "Refresh guest or administrator session") {
                login = true
            }
        } }
        item { Segments(listOf("Network", "State", "Console", "Radio"), tab) { tab = it } }
        when (tab) {
            "Network" -> {
                item { Group("Routing and signal") {
                    SettingRow("Read path", "Companion firmware readback") { send("route show") }
                    SettingRow("Discover path", "Measure repeater path SNR and round-trip time") { approval = "route discover" }
                    SettingRow("Direct routing", "Clear the stored hop path") { approval = "route direct" }
                    SettingRow("Flood routing", "Allow forwarding") { approval = "route flood" }
                    SettingRow("Ping", "Measure repeater status and round-trip time") { send("status") }
                } }
                item { Group("Neighbours and regions") {
                    SettingRow("Neighbours", "Read the reported neighbours") { send("neighbors") }
                    SettingRow("Discover neighbours", "Run the firmware discovery command") { approval = "discover.neighbors" }
                    SettingRow("Regions", "Read the firmware region tree") { send("region") }
                } }
                item { Group("Access groups") {
                    SettingRow("ACL group A", "Read the first access list") { send("get acl a") }
                    SettingRow("ACL group B", "Read the second access list") { send("get acl b") }
                } }
            }
            "State" -> item { Group("Telemetry and firmware") {
                SettingRow("Firmware", "Read version") { send("ver") }
                SettingRow("Telemetry", "Read supported sensor values") { send("telemetry") }
                SettingRow("Historical readings", "Read retained samples") {
                    model.load("$path/history/${node.key}") { history = it.optJSONArray("samples").objects() }
                }
            } }
            "Radio" -> item { Group("Remote radio") {
                SettingRow("Read configuration", "Request frequency, bandwidth, spreading factor and coding rate") { send("get radio") }
                SettingRow("Transmit power", "Read firmware value") { send("get tx") }
                SettingRow("Edit radio settings", "Shared LoRa editor, with temporary changes where supported") { radioEdit = true }
                Text("Use Console for authorized firmware writes. A frequency change can disconnect the repeater.",
                    Modifier.padding(10.dp))
            } }
            else -> item {
                OutlinedTextField(command, { command = it }, label = { Text("Firmware command") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = { approval = command.trim() }, enabled = command.isNotBlank()) { Text("Review command") }
            }
        }
        response?.let { result ->
            item { Group(result.optString("state", "Repeater response")) {
                val highlights = repeaterHighlights(result.opt("result"))
                if (highlights.isNotEmpty()) {
                    Text("Trace highlights", Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium)
                    highlights.forEach { SettingRow(it.first, it.second) }
                }
                StructuredResponse(result.opt("result"))
            } }
        }
        items(history) { entry ->
            Group(entry.optString("kind")) { StructuredResponse(entry.opt("payload")) }
        }
    }
    if (login) AlertDialog(onDismissRequest = { login = false }, title = { Text("Repeater credentials") },
        text = { Column {
            OutlinedTextField(password, { password = it }, label = { Text("Repeater password") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(keep, { keep = it }); Text("  Remember on this phone") }
        } }, confirmButton = { TextButton(enabled = password.isNotBlank(), onClick = {
            if (keep) runCatching { vault.save(vaultKey, password) }.onFailure { model.fail("Could not save repeater credentials") }
            else vault.forget(vaultKey)
            login = false
            send("login")
        }) { Text("Connect") } }, dismissButton = { TextButton(onClick = { login = false }) { Text("Cancel") } })
    approval?.let { pending ->
        AlertDialog(onDismissRequest = { approval = null }, title = { Text("Send to ${node.name}?") },
            text = { Text("${node.radio.label} · $pending\nThe Pi will validate the firmware command. Settings can affect connectivity.") },
            confirmButton = { TextButton(onClick = { approval = null; send(pending, true) }) { Text("Send once") } },
            dismissButton = { TextButton(onClick = { approval = null }) { Text("Cancel") } })
    }
}

/** Prominent SNR/RTT readings from route discovery and repeater status. */
internal fun repeaterHighlights(value: Any?): List<Pair<String, String>> {
    val result = value as? JSONObject ?: return emptyList()
    fun reading(keys: List<String>, label: String, unit: String = ""): Pair<String, String>? {
        val raw = keys.asSequence().map(result::opt).firstOrNull { it != null && it != JSONObject.NULL }
        val text = raw?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: return null
        return label to "$text$unit"
    }
    return listOfNotNull(
        reading(listOf("round_trip_ms", "roundTripMs"), "Round trip", " ms"),
        reading(listOf("snr", "SNR"), "Path SNR", " dB"),
        reading(listOf("rssi", "RSSI"), "Path RSSI", " dBm"),
        reading(listOf("hops", "path_len", "pathLen"), "Hops"),
        reading(listOf("pubkey_pre", "pubkey_prefix"), "Peer prefix")
    )
}

@Composable
private fun StructuredResponse(value: Any?) {
    when (value) {
        null, JSONObject.NULL -> Text("Waiting for the repeater", Modifier.padding(8.dp))
        is JSONObject -> value.keys().asSequence().forEach { key ->
            val field = value.opt(key)
            if (field is JSONObject || field is JSONArray) {
                Text(key.replace('_', ' '), Modifier.padding(8.dp), style = MaterialTheme.typography.titleSmall)
                StructuredResponse(field)
            } else SettingRow(key.replace('_', ' '), field.toString())
        }
        is JSONArray -> (0 until value.length()).forEach { StructuredResponse(value.opt(it)) }
        else -> Text(value.toString(), Modifier.padding(8.dp))
    }
}

@Composable
internal fun RadioSettingsPage(model: MeshViewModel, radio: Radio, reading: JSONObject,
    remoteSubmit: ((JSONObject) -> Unit)? = null, selectedPreset: String? = null, advanced: () -> Unit) {
    val path = "/api/radio/${radio.label}"
    var presets by remember(radio) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var picker by remember { mutableStateOf(false) }
    var term by remember { mutableStateOf("") }
    var changes by remember(radio) { mutableStateOf<JSONObject?>(null) }
    var command by remember(radio) { mutableLongStateOf(0L) }
    var state by remember(radio) { mutableStateOf("") }
    var edited by remember(radio) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var duration by remember(radio) { mutableStateOf("") }
    val fields = linkedMapOf("freq" to "Frequency (MHz)", "bw" to "Bandwidth (kHz)",
        "sf" to "Spreading factor", "cr" to "Coding rate (4/x)")
    LaunchedEffect(radio) { model.load("/api/presets") { presets = it.optJSONArray("presets").objects() } }
    LaunchedEffect(radio, command) {
        if (command > 0) repeat(18) {
            model.load(path) {
                val result = it.optJSONArray("commands").objects().firstOrNull { row -> row.optLong("id") == command }
                if (result != null) {
                    state = result.optString("state")
                    if (state !in listOf("queued", "applying")) command = 0
                }
            }.join()
            delay(2_000)
        }
    }
    LaunchedEffect(presets, selectedPreset) {
        if (selectedPreset != null && edited.isEmpty()) {
            presets.firstOrNull { it.optString("id") == selectedPreset && it.optBoolean("applicable") }
                ?.let { selected -> edited = fields.keys.associateWith { selected.optString(it) } }
        }
    }
    val matched = presets.firstOrNull { matchesPreset(reading, it) }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Group("${radio.label} · Current firmware readings") {
            SettingRow(matched?.optString("name") ?: "Active preset unavailable",
                fields.keys.joinToString(" · ") { reading.field("radio_$it") })
            SettingRow("Transmit power", reading.field("tx_power", " dBm"))
            SettingRow("Choose preset", "Search published or custom configurations") { picker = true }
        } }
        items(fields.entries.toList()) { (key, label) ->
            OutlinedTextField(edited[key] ?: reading.optString("radio_$key", ""), { edited = edited + (key to it) },
                label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        if (remoteSubmit != null) item {
            OutlinedTextField(duration, { duration = it }, label = { Text("Temporary duration (minutes)") },
                supportingText = { Text("Leave blank for permanent configuration") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        item {
            Button(enabled = command == 0L, onClick = {
                val values = fields.keys.associateWith { (edited[it] ?: reading.optString("radio_$it")).toDoubleOrNull() }
                val freq = values["freq"]
                val bw = values["bw"]
                val sf = values["sf"]
                val cr = values["cr"]
                val time = if (duration.isBlank()) 0 else duration.trim().toIntOrNull()
                if (time == null || duration.isNotBlank() && time !in 1..30) {
                    model.fail("Temporary duration must be 1–30 minutes.")
                    return@Button
                }
                if (freq == null || freq !in 902.0..928.0 || bw !in listOf(62.5, 125.0, 250.0, 500.0) ||
                    sf == null || sf !in (7..12).map(Int::toDouble) || cr == null || cr !in (5..8).map(Int::toDouble)) {
                    model.fail("Enter supported US frequency, bandwidth, spreading factor and coding rate.")
                } else changes = JSONObject().put("action", "radio").put("confirm", true)
                    .put("freq", freq).put("bw", bw).put("sf", sf.toInt()).put("cr", cr.toInt()).put("duration", time)
            }) { Text("Review radio change") }
            if (state.isNotEmpty()) Text("Pi readback · $state")
        }
        if (remoteSubmit == null) item {
            SettingRow("Additional radio controls", "Transmit power, identity, advertisements and restart", advanced)
        } else item { TextButton(onClick = advanced) { Text("Return to repeater") } }
    }
    if (picker) AlertDialog(onDismissRequest = { picker = false }, title = { Text("Radio presets") },
        text = { Column {
            OutlinedTextField(term, { term = it }, label = { Text("Search presets") }, singleLine = true)
            LazyColumn(Modifier.heightIn(max = 325.dp)) {
                items(presets.filter { it.optBoolean("applicable") && it.optString("name").contains(term, true) }) { preset ->
                    SettingRow(preset.optString("name"), fields.keys.joinToString(" · ") { preset.field(it) }) {
                        edited = fields.keys.associateWith { preset.optString(it) }
                        picker = false
                    }
                }
            }
        } }, confirmButton = { TextButton(onClick = { picker = false }) { Text("Done") } })
    changes?.let { payload ->
        AlertDialog(onDismissRequest = { changes = null }, title = { Text("Confirm ${radio.label} change") },
            text = { Text(if (remoteSubmit == null) "Only ${radio.label} will change. Nodes must use matching settings to stay reachable."
                else "This can disconnect the repeater. Keep the original settings and serial access available.") },
            confirmButton = { TextButton(onClick = {
                if (remoteSubmit != null) {
                    changes = null
                    remoteSubmit(payload)
                } else model.write(path, payload) { state = "queued"; command = it.optLong("id"); changes = null }
            }) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { changes = null }) { Text("Cancel") } })
    }
}
