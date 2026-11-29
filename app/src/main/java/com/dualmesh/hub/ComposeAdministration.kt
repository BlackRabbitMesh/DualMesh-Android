package com.dualmesh.hub

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject

internal fun matchesPreset(reading: JSONObject, preset: JSONObject): Boolean =
    listOf("freq", "bw", "sf", "cr").all { field ->
        val current = reading.optDouble("radio_$field")
        val expected = preset.optDouble(field)
        current.isFinite() && expected.isFinite() &&
            kotlin.math.abs(current - expected) <= if (field == "freq" || field == "bw") 0.0005 else 0.0
    }

@Composable
internal fun PresetsPage(state: Dashboard, model: MeshViewModel, openRadio: (Radio, String) -> Unit) {
    val path = "/api/presets"
    val context = LocalContext.current
    var catalog by remember(state.origin) { mutableStateOf<JSONObject?>(null) }
    var importFile by remember(state.origin) { mutableStateOf<Uri?>(null) }
    var presets by remember(state.origin) { mutableStateOf<List<JSONObject>?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember(state.origin) { mutableStateOf<JSONObject?>(null) }
    var editor by remember(state.origin) { mutableStateOf<Pair<JSONObject, Boolean>?>(null) }
    var delete by remember(state.origin) { mutableStateOf(false) }
    fun load() = model.load(path) { catalog = it; presets = it.optJSONArray("presets").objects() }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importFile = it }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
        if (target != null) catalog?.let { model.exportJson(context.contentResolver, target, it) }
    }
    importFile?.let { uri ->
        AlertDialog(onDismissRequest = { importFile = null }, title = { Text("Import custom radio presets?") },
            confirmButton = { TextButton(onClick = {
                importFile = null
                model.importPresets(context.contentResolver, uri) { load() }
            }) { Text("Import") } }, dismissButton = { TextButton(onClick = { importFile = null }) { Text("Cancel") } })
    }
    LaunchedEffect(state.origin) { load().join() }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item {
            OutlinedTextField(query, { query = it }, label = { Text("Search presets") }, modifier = Modifier.fillMaxWidth())
            SettingRow("Create custom preset", "Save a reusable LoRa configuration") { editor = JSONObject() to false }
            Radio.entries.forEach { radio ->
                val current = state.radios.optJSONObject(radio.label)?.optJSONObject("info")
                if (current != null) SettingRow("Save current ${radio.label}", "Copy the active settings into a custom preset") {
                    editor = JSONObject().put("name", "${radio.label} current").also { value ->
                        for (field in listOf("freq", "bw", "sf", "cr")) value.put(field, current.opt("radio_$field"))
                    } to false
                }
            }
            Row {
                TextButton(onClick = { open.launch(arrayOf("application/json")) }) { Text("Import") }
                TextButton(enabled = catalog != null, onClick = { save.launch("dualmesh-presets.json") }) { Text("Export") }
            }
            TextButton(onClick = { model.write("$path/refresh", JSONObject()) { load() } }) { Text("Refresh published presets") }
            if (presets == null) Text("Waiting for the Pi preset catalog")
        }
        items(presets.orEmpty().filter { it.optString("name").contains(query.trim(), true) || it.optString("region").contains(query.trim(), true) }
            .sortedByDescending { it.optBoolean("favorite") }, key = { it.getString("id") }) { preset ->
            SettingRow((if (preset.optBoolean("favorite")) "★ " else "") + preset.optString("name"),
                "${preset.field("freq", " MHz")} · ${preset.field("bw", " kHz")} · SF${preset.field("sf")} · 4/${preset.field("cr")}") {
                selected = preset
            }
        }
    }
    selected?.let { value ->
        val id = value.getString("id")
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(value.getString("name")) }, text = {
            Column {
                if (value.has("source")) Text(value.optString("source"))
                if (value.optBoolean("applicable")) Radio.entries.forEach { radio ->
                    TextButton(onClick = { selected = null; openRadio(radio, id) }) { Text("Preview on ${radio.label}") }
                }
                TextButton(onClick = {
                    model.write(path, JSONObject().put("action", "favorite").put("id", id).put("enabled", !value.optBoolean("favorite"))) {
                        selected = null
                        load()
                    }
                }) { Text(if (value.optBoolean("favorite")) "Remove favorite" else "Add favorite") }
                TextButton(onClick = { selected = null; editor = value to false }) { Text("Duplicate") }
                if (value.optBoolean("custom")) {
                    TextButton(onClick = { selected = null; editor = value to true }) { Text("Edit") }
                    TextButton(onClick = { delete = true }) { Text("Delete") }
                }
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Done") } })
        if (delete) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Delete custom preset?") },
            confirmButton = { TextButton(onClick = {
                model.write(path, JSONObject().put("action", "delete").put("id", id)) {
                    delete = false
                    selected = null
                    load()
                }
            }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } })
    }
    editor?.let { (preset, update) ->
        val labels = mapOf("name" to "Name", "freq" to "Frequency (MHz)", "bw" to "Bandwidth (kHz)",
            "sf" to "Spreading factor", "cr" to "Coding rate (4/x)")
        var fields by remember(preset) { mutableStateOf(labels.keys.associateWith { preset.optString(it) }) }
        AlertDialog(onDismissRequest = { editor = null }, title = { Text("Custom preset") }, text = {
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                items(labels.entries.toList()) { (key, label) ->
                    OutlinedTextField(fields.getValue(key), { fields = fields + (key to it) }, label = { Text(label) }, singleLine = true)
                }
            }
        }, confirmButton = { TextButton(onClick = {
            val freq = fields.getValue("freq").toDoubleOrNull()
            val bw = fields.getValue("bw").toDoubleOrNull()
            val sf = fields.getValue("sf").toIntOrNull()
            val cr = fields.getValue("cr").toIntOrNull()
            if (freq?.isFinite() != true || bw?.isFinite() != true || sf == null || cr == null) {
                model.fail("Enter valid numeric LoRa settings.")
            } else {
                val value = JSONObject().put("name", fields.getValue("name").trim()).put("freq", freq)
                    .put("bw", bw).put("sf", sf).put("cr", cr)
                model.write(path, JSONObject().put("action", "save").put("id", if (update) preset.optString("id") else "")
                    .put("preset", value)) { editor = null; load() }
            }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { editor = null }) { Text("Cancel") } })
    }
}

private data class RadioControl(val action: String, val label: String, val fields: List<String> = emptyList())
private val controls = listOf(
    RadioControl("local_name", "Node name", listOf("Name")),
    RadioControl("local_position", "Advertisement position", listOf("Latitude", "Longitude")),
    RadioControl("local_power", "Transmit power (1–22 dBm)", listOf("Power")),
    RadioControl("local_path", "Path hash mode (0–2)", listOf("Mode")),
    RadioControl("local_location", "Advertisement location policy (0–2)", listOf("Policy")),
    RadioControl("local_advert", "Send zero-hop advertisement"),
    RadioControl("local_flood_advert", "Send flooded advertisement"),
    RadioControl("local_restart", "Restart radio")
)

@Composable
internal fun RadioControlsPage(radio: Radio, origin: String, model: MeshViewModel) {
    val path = "/api/radio/${radio.label}"
    var command by remember(origin, radio) { mutableStateOf(0L) }
    var jobs by remember(origin, radio) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selected by remember(origin, radio) { mutableStateOf<RadioControl?>(null) }
    LaunchedEffect(path, origin) {
        while (true) {
            model.load(path) { jobs = it.optJSONArray("commands").objects() }.join()
            delay(4_000)
        }
    }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        items(controls) { control -> SettingRow(control.label, radio.label) { selected = control } }
        if (command > 0) item {
            val job = jobs.firstOrNull { it.optLong("id") == command }
            SettingRow("Command #$command", job?.optString("state") ?: "Queued")
        }
    }
    selected?.let { control ->
        var input by remember(control) { mutableStateOf(control.fields.map { "" }) }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("${radio.label} · ${control.label}") }, text = {
            Column {
                Text("This command applies to the ${radio.label} radio.")
                control.fields.forEachIndexed { index, label ->
                    OutlinedTextField(input[index], { text -> input = input.toMutableList().also { it[index] = text } },
                        label = { Text(label) }, singleLine = true)
                }
            }
        }, confirmButton = { TextButton(onClick = {
            val payload = JSONObject().put("action", control.action).put("confirm", true)
            when (control.action) {
                "local_name" -> payload.put("name", input[0].trim())
                "local_position" -> {
                    val lat = input[0].toDoubleOrNull()
                    val lon = input[1].toDoubleOrNull()
                    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                        model.fail("Enter valid latitude and longitude.")
                        return@TextButton
                    }
                    payload.put("lat", lat).put("lon", lon)
                }
                "local_path", "local_power", "local_location" -> {
                    val value = input[0].trim().toIntOrNull()
                    if (value == null) { model.fail("Enter a whole number."); return@TextButton }
                    payload.put("value", value)
                }
            }
            model.write(path, payload) { command = it.optLong("id"); selected = null }
        }) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun CoverageAndUpdatesPage(state: Dashboard, model: MeshViewModel) {
    val context = LocalContext.current
    var coverage by remember(state.origin) { mutableStateOf<Map<Radio, JSONObject>>(emptyMap()) }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        items(Radio.entries) { radio ->
            val result = coverage[radio]
            val summary = result?.optJSONObject("coverage")
            Group("MeshMapper · ${radio.label}") {
                SettingRow("Load coverage", when {
                    result == null -> "Query the configured regional feed"
                    !result.optBoolean("configured") -> "No regional API credential configured on the Pi"
                    summary == null -> "No coverage summary returned"
                    else -> "${summary.field("region_name")} · ${summary.field("total_squares")} cells · ${summary.field("point_count")} observations"
                }) { model.load("/api/meshmapper/coverage/${radio.label}") { coverage = coverage + (radio to it) } }
            }
        }
        item {
            SettingRow("Official releases", "APK downloads, checksums and Pi recovery instructions") {
                val release = if (context.packageName.endsWith(".test")) {
                    "${OfficialUpdates.RELEASES}/tag/dualmesh-hub-test-comparison-1"
                } else OfficialUpdates.RELEASES
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release)))
                } catch (_: android.content.ActivityNotFoundException) {
                    model.fail("Install a web browser to open release downloads.")
                }
            }
        }
    }
}
