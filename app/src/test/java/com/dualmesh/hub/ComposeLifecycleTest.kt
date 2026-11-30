package com.dualmesh.hub

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeLifecycleTest {
    private fun fixture(path: String): JSONObject = if (path.startsWith("/api/sync")) JSONObject()
        .put("events", JSONArray())
        .put("outgoing", JSONArray())
        .put("pending", JSONArray())
        .put("online", true)
        .put("contacts", JSONArray())
        .put("more", false)
    else JSONObject().put("radios", JSONObject())

    private fun seedCursor(app: Application, origin: String, radio: Radio, cursor: Long) {
        val values = ContentValues().apply {
            put("scope", "$origin|${radio.label}")
            put("cursor", cursor)
            put("online", 1)
            put("checked", System.currentTimeMillis())
            put("contacts", "[]")
        }
        HubStore.get(app).writableDatabase.insertWithOnConflict(
            "sync", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Test
    fun previewSyncRequiresAnActiveServiceOwner() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("hub", 0).edit().putBoolean("mesh_enabled", true).apply()
        val event = JSONObject().put("id", 7).put("event_type", "text").put("payload", "{}")
        val response = { JSONObject()
            .put("events", JSONArray().put(event))
            .put("outgoing", JSONArray())
            .put("pending", JSONArray())
            .put("online", true)
            .put("contacts", JSONArray())
            .put("more", false) }

        val unpaired = "https://unpaired-sync.example"
        seedCursor(app, unpaired, Radio.USA, 6)
        MeshRepository(app, credential = { "" }, request = { _, _, _, _ -> response() })
            .sync(unpaired, Radio.USA)
        val store = HubStore.get(app)
        val unpairedScope = "$unpaired|USA"
        assertEquals(7L, store.cursor(unpairedScope))
        assertEquals(1, store.messages(unpairedScope, "in", 0, 100).size)
        assertEquals(1, store.unread(unpairedScope).size)

        val paired = "https://paired-sync.example"
        seedCursor(app, paired, Radio.USA, 6)
        MeshRepository(app, credential = { "device-token" }, request = { _, _, _, _ -> response() })
            .sync(paired, Radio.USA)
        val pairedScope = "$paired|USA"
        assertEquals(6L, store.cursor(pairedScope))
        assertEquals(0, store.messages(pairedScope, "in", 0, 100).size)
        assertEquals(0, store.unread(pairedScope).size)
    }

    @Test
    fun changingPiOriginStopsBackgroundMessaging() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("hub", 0).edit().putString("url", "https://first-origin.example").apply()
        var stops = 0
        val repository = MeshRepository(app, credential = { "" }, request = { _, path, _, _ -> fixture(path) })
        val model = MeshViewModel(app, repository) { stops++ }

        model.connect("https://first-origin.example")
        assertEquals(0, stops)
        model.connect("https://second-origin.example")
        assertEquals(1, stops)
    }
}
