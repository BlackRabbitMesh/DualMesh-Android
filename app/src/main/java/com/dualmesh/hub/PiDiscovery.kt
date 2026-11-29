package com.dualmesh.hub

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.annotation.MainThread

/** Resolves advertised servers without granting trust or initiating pairing. */
internal class PiDiscovery(context: Context, private val found: (String) -> Unit, private val failed: () -> Unit) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    @Volatile private var active = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, error: Int) { main.post { if (active) failed() } }
        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        override fun onServiceFound(service: NsdServiceInfo) {
            main.post {
                if (active && waiting.size < 20) {
                    waiting.addLast(service)
                    resolveNext()
                }
            }
        }
        override fun onServiceLost(service: NsdServiceInfo) = Unit
    }

    @MainThread fun start() {
        active = true
        runCatching { requireNotNull(manager).discoverServices("_dualmesh._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { failed() }
    }

    @MainThread fun stop() {
        active = false
        waiting.clear()
        runCatching { manager?.stopServiceDiscovery(listener) }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (!active || resolving) return
        val next = waiting.removeFirstOrNull() ?: return
        resolving = true
        val callback = object : NsdManager.ResolveListener {
            override fun onResolveFailed(service: NsdServiceInfo, error: Int) {
                main.post { resolving = false; resolveNext() }
            }
            override fun onServiceResolved(service: NsdServiceInfo) {
                val hostname = service.attributes["hostname"]?.toString(Charsets.UTF_8)
                    ?: service.host?.hostAddress.orEmpty().substringBefore('%').let { if (':' in it) "[$it]" else it }
                val origin = runCatching { HubClient.origin("https://$hostname:${service.port}") }.getOrNull()
                main.post {
                    resolving = false
                    if (active && origin != null) found(origin)
                    resolveNext()
                }
            }
        }
        runCatching { requireNotNull(manager).resolveService(next, callback) }
            .onFailure { resolving = false; resolveNext() }
    }
}
