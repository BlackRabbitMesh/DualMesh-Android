package com.dualmesh.hub

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun DeviceSettingsPage(state: Dashboard, model: MeshViewModel) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("hub", 0) }
    var background by remember { mutableStateOf(prefs.getBoolean("mesh_enabled", true)) }
    var gpsStatus by remember { mutableStateOf(prefs.getString("status", "Tracking stopped").orEmpty()) }
    var meshStatus by remember { mutableStateOf(prefs.getString("mesh_status", "Waiting for Pi").orEmpty()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "status" -> gpsStatus = prefs.getString("status", "Tracking stopped").orEmpty()
                "mesh_status" -> meshStatus = prefs.getString("mesh_status", "Waiting for Pi").orEmpty()
                "mesh_enabled" -> background = prefs.getBoolean("mesh_enabled", true)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val gps = Intent(context, TrackingService::class.java)
    fun startGps() {
        runCatching { context.startForegroundService(gps) }
            .onFailure { model.fail(it.message ?: "Could not start GPS tracking.") }
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) startGps()
        else model.fail("Precise location permission is required for GPS tracking.")
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Group("Messaging") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Background messaging", Modifier.weight(1f))
                    Switch(checked = background, onCheckedChange = { enabled ->
                        prefs.edit().putBoolean("mesh_enabled", enabled).apply()
                        val service = Intent(context, MeshService::class.java)
                        if (!enabled) context.stopService(service)
                        else if (state.paired) runCatching { context.startForegroundService(service) }
                            .onFailure { model.fail(it.message ?: "Could not start background messaging.") }
                    })
                }
                Text(if (!background) "Background messaging paused" else if (!state.paired) "Pair with the Pi to start" else meshStatus,
                    Modifier.padding(horizontal = 12.dp))
                SettingRow("Notification permissions", "Manage mesh message alerts") {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }
        }
        item {
            Group("Phone GPS") {
                Text(gpsStatus, Modifier.padding(12.dp))
                Row {
                    TextButton(enabled = state.paired, onClick = {
                        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps()
                        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }) { Text("Start GPS") }
                    TextButton(onClick = { context.stopService(gps) }) { Text("Stop GPS") }
                }
            }
        }
    }
}
