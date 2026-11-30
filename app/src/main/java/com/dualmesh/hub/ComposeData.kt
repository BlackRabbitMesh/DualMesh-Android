package com.dualmesh.hub

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class Radio(val label: String) { USA("USA"), Philly("Philly") }
internal data class ThreadRef(val radio: Radio, val key: String)
internal data class ChatRow(val ref: ThreadRef, val thread: Conversations.Thread, val room: Boolean, val writable: Boolean)
internal fun chatOrder(isPinned: (ThreadRef) -> Boolean): Comparator<ChatRow> =
    compareByDescending<ChatRow> { isPinned(it.ref) }
        .thenByDescending { row -> row.thread.latest()?.time ?: 0L }

internal data class MeshNode(val radio: Radio, val data: JSONObject) {
    val key get() = data.optString("key")
    val name get() = Conversations.contactName(data)
}
internal fun canStartConversation(node: MeshNode): Boolean = node.data.optInt("hidden") != 1
internal fun hiddenSuffix(node: MeshNode): String = if (canStartConversation(node)) "" else " · Hidden"
internal data class Dashboard(
    val origin: String,
    val network: String,
    val chats: List<ChatRow> = emptyList(),
    val nodes: List<MeshNode> = emptyList(),
    val radios: JSONObject = JSONObject(),
    val piReachable: Boolean? = null,
    val reception: JSONObject = JSONObject(),
    val map: JSONObject = JSONObject(),
    val paired: Boolean = false,
    val pairing: PairingStatus? = null,
    val error: String? = null,
    val theme: String = "System",
    val revision: Long = 0
)

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

/**
 * A Pi is considered reachable when any authenticated transport completed. A reachability
 * result must not depend on one endpoint returning a particular payload shape, otherwise a
 * reachable Pi with an empty monitor response is reported as offline while sync succeeds.
 */
internal fun piReachable(monitor: JSONObject?, reception: JSONObject?, syncOk: Boolean, sessionOk: Boolean): Boolean =
    monitor != null || reception != null || syncOk || sessionOk

/** Noise floor is retained radio state, never a substitute for live packet RSSI. */
internal fun radioNoiseFloor(radios: JSONObject, radio: String): String {
    val value = radios.optJSONObject(radio)?.optJSONObject("signal")?.opt("noise_floor")
    return if (value == null || value == JSONObject.NULL || value.toString().isBlank()) {
        "Unavailable"
    } else "$value dBm"
}

internal class MeshRepository(
    app: Application,
    private val credential: (String) -> String = { DevicePairing(app).credential(it) },
    private val request: (String, String, String, JSONObject?) -> JSONObject =
        { origin, path, method, body -> HubClient.request(origin, path, method, body) }
) {
    val preferences = app.getSharedPreferences("hub", 0)
    val pairing = DevicePairing(app)
    private val store = HubStore.get(app)

    fun scope(origin: String, radio: Radio) = "$origin|${radio.label}"
    fun read(origin: String, radio: Radio): Pair<List<ChatRow>, List<MeshNode>> {
        val key = scope(origin, radio)
        val book = Conversations(store.contacts(key), store.messages(key, "in", 0, 200),
            store.messages(key, "out", 0, 200), store.unread(key), store.channels(key))
        val rows = book.threads.values.filter {
            !it.channel || it.address == "0" || book.configured(it.address) || it.messages.isNotEmpty()
        }.map {
            ChatRow(ThreadRef(radio, it.key()), it, !it.channel && book.isRoom(it.address),
                if (it.channel) book.canSend(it.address) else it.address.matches(Regex("[0-9a-f]{64}")))
        }
        return rows to book.contacts.objects().map { MeshNode(radio, it) }
    }

    fun markRead(origin: String, row: ChatRow) = store.markRead(scope(origin, row.ref.radio), row.thread.unread)
    fun sync(origin: String, radio: Radio) {
        val key = scope(origin, radio)
        val path = "/api/sync/${radio.label}?watch=" + store.pendingIds(key)
        // Preview mode is safe only while MeshService owns forward sync for a paired Pi.
        // Without a credential the service is stopped, so the UI must persist incoming events itself.
        if (preferences.getBoolean("mesh_enabled", true) && credential(origin).isNotEmpty()) {
            store.applyPreview(key, get(origin, path))
        } else {
            repeat(5) {
                val cursor = store.cursor(key)
                val sync = get(origin, if (cursor < 0) path else "$path&after=$cursor")
                store.apply(key, sync, true)
                if (cursor < 0 || !sync.optBoolean("more")) return
            }
        }
    }

    fun get(origin: String, path: String): JSONObject = request(origin, path, "GET", null)

    fun send(origin: String, ref: ThreadRef, body: String, requestId: String): JSONObject {
        val channel = ref.key.startsWith("channel:")
        val address = ref.key.substringAfter(':')
        val payload = JSONObject().put("kind", if (channel) "channel" else "direct")
            .put("target", if (channel) Conversations.slot(address) else address)
            .put("body", body.trim()).put("request_id", requestId)
        if (channel) payload.put("channel_generation", Conversations.generation(address))
        return HubClient.request(origin, "/api/messages/${ref.radio.label}", "POST", payload)
    }
}

internal class MeshViewModel internal constructor(
    app: Application,
    private val repository: MeshRepository,
    private val stopMessaging: () -> Unit
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, MeshRepository(app), { stopService(app) })

    private val preferences = repository.preferences
    private val initialOrigin = preferences.getString("url", HubClient.DEFAULT_ORIGIN) ?: HubClient.DEFAULT_ORIGIN
    private val view = MutableStateFlow(Dashboard(initialOrigin,
        if (preferences.getBoolean("combined_inbox", false)) "Both"
        else preferences.getString("radio", "USA") ?: "USA",
        theme = preferences.getString("theme", "System") ?: "System"))
    val state = view.asStateFlow()
    private val packetState = MutableStateFlow(JSONObject())
    val packets = packetState.asStateFlow()
    private val sendingState = MutableStateFlow(false)
    val sending = sendingState.asStateFlow()

    fun network(value: String) {
        preferences.edit().putBoolean("combined_inbox", value == "Both").apply()
        if (value != "Both") preferences.edit().putString("radio", value).apply()
        view.update { it.copy(network = value) }
    }

    fun theme(value: String) {
        preferences.edit().putString("theme", value).apply()
        view.update { it.copy(theme = value) }
    }

    fun connect(address: String): Boolean {
        val origin = runCatching { HubClient.origin(if ("://" in address) address else "https://$address") }
            .getOrElse { fail("Enter a valid Pi hostname or HTTPS address."); return false }
        val changed = view.value.origin != origin
        preferences.edit().putString("url", origin).apply()
        view.update { Dashboard(origin, it.network, theme = it.theme) }
        // The old service owner must not keep syncing or notifying on a Pi that is not paired.
        if (changed) stopBackgroundMessaging()
        refresh()
        return true
    }

    fun load(path: String, onLoaded: (JSONObject) -> Unit) = api(path, "GET", null, onLoaded)
    fun write(path: String, data: JSONObject, onSuccess: (JSONObject) -> Unit) = api(path, "POST", data, onSuccess)
    private fun api(path: String, method: String, data: JSONObject?, onSuccess: (JSONObject) -> Unit) = viewModelScope.launch {
        val origin = view.value.origin
        if (method != "GET" && !view.value.paired) {
            fail("Pair this phone in Pi connection settings first.")
            return@launch
        }
        runCatching { withContext(Dispatchers.IO) { HubClient.request(origin, path, method, data) } }
            .onSuccess { if (view.value.origin == origin) onSuccess(it) }
            .onFailure { if (view.value.origin == origin) fail(it.message ?: "Pi request failed.") }
    }

    fun poll() = viewModelScope.launch {
        while (true) {
            refreshNow()
            delay(6_000)
        }
    }

    fun refresh() = viewModelScope.launch { refreshNow() }
    private fun stopBackgroundMessaging() = stopMessaging()
    private suspend fun refreshNow() {
        val origin = view.value.origin
        val result = withContext(Dispatchers.IO) {
            coroutineScope {
                val radios = async { runCatching { repository.get(origin, "/api/monitor").optJSONObject("radios") }.getOrNull() }
                val reception = async { runCatching { repository.get(origin, "/api/reception").optJSONObject("radios") }.getOrNull() }
                val catalog = Radio.entries.map { radio ->
                    async {
                        val synced = runCatching { repository.sync(origin, radio) }.isSuccess
                        val rows = runCatching { repository.read(origin, radio) }.getOrDefault(emptyList<ChatRow>() to emptyList())
                        synced to rows
                    }
                }.awaitAll()
                Triple(catalog, radios.await(), reception.await())
            }
        }
        val sessionOk = withContext(Dispatchers.IO) {
            val saved = repository.pairing.credential(origin)
            if (saved.isEmpty()) false else {
                val error = runCatching { repository.get(origin, "/api/admin/session") }.exceptionOrNull()
                when {
                    error is HubClient.HttpError && error.status == 403 -> {
                        repository.pairing.forget(origin)
                        stopBackgroundMessaging()
                        false
                    }
                    error == null -> true
                    else -> false
                }
            }
        }
        val paired = withContext(Dispatchers.IO) { repository.pairing.credential(origin).isNotEmpty() }
        val reachable = piReachable(result.second, result.third, result.first.any { it.first }, sessionOk)
        view.update {
            if (it.origin != origin) it else it.copy(chats = result.first.flatMap { entry -> entry.second.first },
                nodes = result.first.flatMap { entry -> entry.second.second },
                radios = result.second ?: it.radios, piReachable = reachable,
                reception = result.third ?: it.reception, paired = paired)
        }
    }

    private var pairRequest: kotlinx.coroutines.Job? = null
    fun pair() {
        if (pairRequest?.isActive == true) return
        val origin = view.value.origin
        pairRequest = viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.pairing.request(origin) } }
                .onSuccess { result ->
                    view.update { if (it.origin != origin) it else it.copy(pairing = result, paired = result.status == "approved", error = null) }
                }.onFailure { fail(it.message ?: "Could not reach the Pi over HTTPS.") }
        }
    }

    fun forget() {
        val origin = view.value.origin
        write("/api/device/revoke", JSONObject()) {
            repository.pairing.forget(origin)
            stopBackgroundMessaging()
            view.update { state -> if (state.origin == origin) state.copy(paired = false, pairing = null) else state }
        }
    }

    fun markRead(row: ChatRow) {
        val origin = view.value.origin
        viewModelScope.launch(Dispatchers.IO) { repository.markRead(origin, row) }
    }

    private fun conversationPreference(ref: ThreadRef, field: String): String {
        val type = if (ref.key.startsWith("channel:")) "channel" else "direct"
        return "$type:${view.value.origin}|${ref.radio.label}|${ref.key.substringAfter(':')}|$field"
    }
    fun preference(ref: ThreadRef, field: String) = preferences.getBoolean(conversationPreference(ref, field), false)
    fun toggle(ref: ThreadRef, field: String) {
        val key = conversationPreference(ref, field)
        preferences.edit().putBoolean(key, !preferences.getBoolean(key, false)).apply()
        view.update { it.copy(revision = it.revision + 1) }
    }

    private fun nodePreference(node: MeshNode) = "favorite:${repository.scope(view.value.origin, node.radio)}|${node.key}"
    fun favorite(node: MeshNode) = preferences.getBoolean(nodePreference(node), false)
    fun toggleFavorite(node: MeshNode) {
        val key = nodePreference(node)
        preferences.edit().putBoolean(key, !preferences.getBoolean(key, false)).apply()
        view.update { it.copy(revision = it.revision + 1) }
    }

    fun draft(ref: ThreadRef): String = preferences.getString(draftKey(ref), "") ?: ""
    fun draft(ref: ThreadRef, value: String) = preferences.edit().putString(draftKey(ref), value).apply()
    private fun draftKey(ref: ThreadRef) = "draft:${view.value.origin}|${ref.radio.label}|${ref.key}"

    fun send(row: ChatRow, value: String, done: () -> Unit) {
        if (!view.value.paired) { fail("Pair this phone before sending."); return }
        if (sendingState.value || !row.writable || value.isBlank() || value.trim().toByteArray().size > 120) return
        val origin = view.value.origin
        val requestKey = "request:${draftKey(row.ref)}"
        val messageKey = "$requestKey:body"
        val id = preferences.getString(requestKey, null)?.takeIf { preferences.getString(messageKey, null) == value }
            ?: UUID.randomUUID().toString().also {
                preferences.edit().putString(requestKey, it).putString(messageKey, value).apply()
            }
        sendingState.value = true
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.send(origin, row.ref, value, id) } }
                .onSuccess {
                    preferences.edit().remove(messageKey).remove(requestKey).apply()
                    if (view.value.origin == origin) {
                        if (draft(row.ref) == value) {
                            draft(row.ref, "")
                            done()
                        }
                    }
                    refresh()
                }.onFailure { fail(it.message ?: "Message could not be queued.") }
            sendingState.value = false
        }
    }

    fun loadMap() = viewModelScope.launch {
        val origin = view.value.origin
        runCatching { withContext(Dispatchers.IO) { repository.get(origin, "/api/map") } }
            .onSuccess { data -> view.update { if (it.origin == origin) it.copy(map = data) else it } }
            .onFailure { fail(it.message ?: "Map observations are unavailable.") }
    }

    suspend fun traffic(network: String, query: String) {
        val origin = view.value.origin
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        runCatching { withContext(Dispatchers.IO) { repository.get(origin, "/api/traffic?radio=${if (network == "Both") "All" else network}&limit=120&q=$encoded") } }
            .onSuccess { if (view.value.origin == origin) packetState.value = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (view.value.origin == origin) fail(it.message ?: "Packet history is unavailable.")
            }
    }

    fun importPresets(resolver: android.content.ContentResolver, uri: android.net.Uri, complete: () -> Unit) = viewModelScope.launch {
        val origin = view.value.origin
        runCatching {
            withContext(Dispatchers.IO) {
                val content = requireNotNull(resolver.openInputStream(uri)).use { stream ->
                    val buffer = ByteArray(8192)
                    val document = java.io.ByteArrayOutputStream()
                    while (true) {
                        val size = stream.read(buffer)
                        if (size == -1) break
                        require(document.size() + size <= 1_000_000) { "The preset file is too large." }
                        document.write(buffer, 0, size)
                    }
                    document.toString("UTF-8")
                }
                JSONObject(content).getJSONArray("presets")
            }
        }.onSuccess { entries ->
            if (view.value.origin == origin) write("/api/presets", JSONObject().put("action", "import").put("presets", entries)) { complete() }
        }.onFailure { fail(it.message ?: "Could not read the preset file.") }
    }

    private fun exportText(resolver: android.content.ContentResolver, target: android.net.Uri, body: String) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) {
            requireNotNull(resolver.openOutputStream(target)).use { it.write(body.toByteArray()) }
        } }.onFailure { fail("Could not export the file.") }
    }

    fun exportJson(resolver: android.content.ContentResolver, target: android.net.Uri, snapshot: JSONObject) =
        exportText(resolver, target, snapshot.toString(2))

    fun exportCsv(resolver: android.content.ContentResolver, target: android.net.Uri, snapshot: JSONObject) =
        exportText(resolver, target, trafficCsv(snapshot))

    fun fail(message: String) = view.update { it.copy(error = message) }
    fun clearError() = view.update { it.copy(error = null) }

    companion object {
        private fun stopService(app: Application) {
            runCatching { app.stopService(android.content.Intent(app, MeshService::class.java)) }
        }
    }
}
