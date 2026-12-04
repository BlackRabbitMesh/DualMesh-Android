package com.dualmesh.hub

import android.app.Application
import android.content.Context

class HubApplication : Application() {
    lateinit var hotspot: PiHotspot
        private set
    override fun onCreate() {
        super.onCreate()
        hotspot = PiHotspot(this)
        HubClient.localClient = java.util.function.Function(hotspot::httpsClient)
        val vault = DevicePairing(this)
        HubClient.deviceCredential = java.util.function.Function { origin -> vault.credential(origin) }
    }
}

internal class DevicePairing(context: Context) {
    private val vault = PiCredentials(context.getSharedPreferences("paired-devices", Context.MODE_PRIVATE))
    private val pending = PiCredentials(context.getSharedPreferences("pairing-pending", Context.MODE_PRIVATE))

    fun credential(origin: String): String = runCatching { vault.load(origin) }.getOrDefault("")
    fun forget(origin: String) {
        vault.forget(origin)
        pending.forget(origin)
    }

    fun request(origin: String): PairingStatus {
        val credential = pending.load(origin).ifEmpty {
            val random = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
            ("dm-device-v1." + random.joinToString("") { "%02x".format(it.toInt() and 255) })
                .also { pending.save(origin, it) }
        }
        val response = HubClient.request(origin, "/api/pairing/request", "POST",
            org.json.JSONObject().put("label", android.os.Build.MODEL), credential)
        val status = response.getString("status")
        if (status == "approved") {
            vault.save(origin, credential)
            pending.forget(origin)
        } else if (status == "revoked") {
            forget(origin)
        }
        return PairingStatus(response.getString("id"), status)
    }
}

internal data class PairingStatus(val id: String, val status: String)
