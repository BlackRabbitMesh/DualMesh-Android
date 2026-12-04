package com.dualmesh.hub

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

@Composable
internal fun HotspotSettings(state: Dashboard, model: MeshViewModel) {
    val app = LocalContext.current.applicationContext as HubApplication
    val hotspot = app.hotspot
    val connection by hotspot.status.collectAsStateWithLifecycle()
    var internet by remember { mutableStateOf(hotspot.internetStatus()) }
    var editing by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(hotspot.enabled) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hotspot.permitted()) hotspot.retry()
        else model.fail("Android needs Wi-Fi access to connect to the Pi hotspot.")
    }
    fun connect() {
        if (Build.VERSION.SDK_INT < 29 || hotspot.permitted()) hotspot.retry()
        else permission.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(hotspot.permission())
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    LaunchedEffect(hotspot, connection) {
        while (true) {
            internet = hotspot.internetStatus()
            delay(2_000)
        }
    }

    Group("Pi hotspot and internet") {
        SettingRow("Hotspot", connection)
        SettingRow("Pi HTTPS", when (state.piReachable) {
            true -> "Reachable"
            false -> "Unavailable"
            null -> "Checking"
        })
        Radio.entries.forEach { radio ->
            val reading = state.radios.optJSONObject(radio.label)
            SettingRow("${radio.label} radio", when {
                state.piReachable != true || reading == null -> "Status unavailable"
                reading.optBoolean("online") -> "Online"
                else -> "Offline"
            })
        }
        SettingRow("Android internet", internet)
        Row {
            TextButton(onClick = { editing = true }) { Text("Configure hotspot") }
            if (saved) TextButton(onClick = { connect() }) { Text("Retry hotspot") }
        }
        if (saved) TextButton(onClick = { hotspot.disable(); saved = false }) { Text("Turn off automatic hotspot") }
    }

    if (editing) {
        var ssid by remember { mutableStateOf(hotspot.ssid) }
        var password by remember { mutableStateOf("") }
        var dhcp by remember { mutableStateOf(hotspot.useDhcp) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Pi hotspot") }, text = {
            Column {
                Text("Use the exact name and WPA2 password of your Pi's hotspot. Android may ask to approve the connection.")
                OutlinedTextField(ssid, { ssid = it }, label = { Text("Hotspot name") }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("Hotspot password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                Row {
                    Checkbox(dhcp, { dhcp = it })
                    Text("The Pi runs this hotspot. Find the Pi using its hotspot’s DHCP address.",
                        Modifier.padding(top = 8.dp))
                }
            }
        }, confirmButton = { TextButton(onClick = {
            runCatching { hotspot.save(ssid, password, dhcp) }
                .onSuccess { saved = true; editing = false; connect() }
                .onFailure { model.fail(it.message ?: "Could not save hotspot settings.") }
        }) { Text("Save and connect") } }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
    }
}
