package com.dualmesh.hub

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.jcraft.jsch.SocketFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit

/** Owns one local-only request per app. Never changes the process default network. */
class PiHotspot(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(ConnectivityManager::class.java)
    private val prefs = app.getSharedPreferences("pi-hotspot", Context.MODE_PRIVATE)
    private val vault = PiCredentials(app.getSharedPreferences("pi-hotspot-vault", Context.MODE_PRIVATE))
    private val main = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var foreground = false
    private var background = false
    private var terminal = false
    private var tracking = false
    private var needsRetry = false
    private val state = MutableStateFlow("Off")
    val status = state.asStateFlow()
    val ssid: String get() = prefs.getString("ssid", "DualMesh-HUB").orEmpty()
    val enabled: Boolean get() = prefs.getBoolean("enabled", false)
    val useDhcp: Boolean get() = prefs.getBoolean("dhcp", true)
    private val origin: String get() = app.getSharedPreferences("hub", Context.MODE_PRIVATE)
        .getString("url", HubClient.DEFAULT_ORIGIN) ?: HubClient.DEFAULT_ORIGIN

    @Volatile private var route: Route? = null
    private data class Route(val network: Network, val resolver: PiHostResolver, val http: OkHttpClient) {
        private var previousOrigin: String? = null
        private var previousRoute: PiHttpRoute? = null

        @Synchronized fun httpFor(origin: String): PiHttpRoute {
            previousRoute?.takeIf { previousOrigin == origin }?.let { return it }
            val result = piHttpRoute(http, origin, resolver.hotspotOwner != null)
            previousOrigin = origin
            previousRoute = result
            return result
        }
    }

    fun permission() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION

    fun permitted() = app.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    fun save(name: String, passphrase: String, dhcp: Boolean) {
        require(name.isNotBlank() && name.toByteArray().size in 1..32) { "Enter the exact hotspot name (1–32 bytes)." }
        val password = passphrase.ifEmpty { if (name == ssid) vault.load(name) else "" }
        require(password.length in 8..63 && password.all { it.code in 32..126 }) {
            "Enter the hotspot WPA2 password (8–63 ASCII characters)."
        }
        val previous = ssid
        vault.save(name, password)
        if (previous != name) vault.forget(previous)
        prefs.edit().putString("ssid", name).putBoolean("dhcp", dhcp).putBoolean("enabled", true).apply()
        stop()
        retry()
    }

    fun disable() {
        prefs.edit().putBoolean("enabled", false).apply()
        stop()
        state.value = "Off"
    }

    fun foreground(active: Boolean) {
        foreground = active
        if (active) request() else releaseIfIdle()
    }

    fun background(active: Boolean) {
        background = active
        releaseIfIdle()
    }

    fun tracking(active: Boolean) {
        tracking = active
        releaseIfIdle()
    }

    fun terminal(active: Boolean) {
        terminal = active
        releaseIfIdle()
    }

    fun retry() {
        needsRetry = false
        request()
    }

    fun internetStatus(): String {
        val caps = manager?.let { service -> service.activeNetwork?.let(service::getNetworkCapabilities) }
        return when {
            caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "Internet unavailable"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Internet via cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Internet via Wi-Fi"
            else -> "Internet available"
        }
    }

    private fun releaseIfIdle() {
        if (!foreground && !background && !terminal && !tracking) {
            stop()
            if (enabled) state.value = "Paused until DualMesh opens"
        }
    }

    private fun stop() {
        val current = callback
        callback = null
        setRoute(null)
        if (current != null) runCatching { manager?.unregisterNetworkCallback(current) }
    }

    private fun setRoute(next: Route?) {
        val previous = route
        route = next
        previous?.http?.connectionPool?.evictAll()
    }

    private fun request() {
        if (!foreground || !enabled || needsRetry || callback != null) return
        if (Build.VERSION.SDK_INT < 29 || manager == null) {
            state.value = "Automatic hotspot requires Android 10 or newer"
            return
        }
        if (!permitted()) {
            state.value = "Allow nearby Wi-Fi access to connect"
            return
        }
        try {
            val wifi = WifiNetworkSpecifier.Builder()
                .setSsid(ssid).setWpa2Passphrase(vault.load(ssid)).build()
            val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(wifi).build()
            val listener = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (callback === this) state.value = "Waiting for hotspot address"
                }

                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                    if (callback !== this) return
                    val router = properties.routes.firstOrNull {
                        it.isDefaultRoute && it.gateway is java.net.Inet4Address
                    }?.gateway
                    val dhcp = if (Build.VERSION.SDK_INT >= 30) properties.dhcpServerAddress else null
                    val resolver = PiHostResolver(
                        if (useDhcp) dhcp ?: router else null, network::getAllByName
                    )
                    val client = OkHttpClient.Builder().socketFactory(network.socketFactory)
                        .dns(object : Dns { override fun lookup(hostname: String) = resolver.lookup(hostname) }).proxy(Proxy.NO_PROXY)
                        .followRedirects(false).followSslRedirects(false)
                        .retryOnConnectionFailure(false)
                        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
                        .callTimeout(12, TimeUnit.SECONDS).build()
                    setRoute(Route(network, resolver, client))
                    state.value = "Connected to $ssid"
                }

                override fun onLost(network: Network) {
                    if (callback !== this || (route != null && route?.network != network)) return
                    setRoute(null)
                    // Keep the request registered so Android can reassociate without a new prompt.
                    state.value = "Hotspot lost · waiting to reconnect"
                }

                override fun onUnavailable() {
                    if (callback !== this) return
                    stop()
                    needsRetry = true
                    state.value = "Hotspot unavailable · tap Retry hotspot"
                }
            }
            callback = listener
            state.value = "Requesting $ssid"
            manager.requestNetwork(request, listener, main, 25_000)
        } catch (_: Exception) {
            stop()
            needsRetry = true
            state.value = "Hotspot request failed · check Wi-Fi and permissions"
        }
    }

    fun httpsClient(requestOrigin: String): PiHttpRoute? =
        if (requestOrigin == origin) route?.httpFor(requestOrigin) else null

    fun sshSocket(activityOrigin: String?, host: String): SocketFactory? {
        val current = route ?: return null
        if (activityOrigin != origin || !samePiHost(origin, host)) return null
        return object : SocketFactory {
            override fun createSocket(host: String, port: Int): Socket {
                var failure: java.io.IOException? = null
                for (address in current.resolver.lookup(host.removeSurrounding("[", "]"))) {
                    val socket = current.network.socketFactory.createSocket()
                    try {
                        socket.connect(InetSocketAddress(address, port), 10_000)
                        return socket
                    } catch (error: java.io.IOException) {
                        failure = error
                        socket.close()
                    }
                }
                throw failure ?: java.io.IOException("Pi host unavailable")
            }
            override fun getInputStream(socket: Socket) = socket.getInputStream()
            override fun getOutputStream(socket: Socket) = socket.getOutputStream()
        }
    }
}

data class PiHttpRoute(val client: OkHttpClient, val transportOrigin: String, val hostHeader: String?)

internal fun piHttpRoute(http: OkHttpClient, origin: String, discoveredAddress: Boolean): PiHttpRoute {
    val host = URI.create(origin).host.removeSurrounding("[", "]")
    return if (discoveredAddress && (host.matches(Regex("[0-9.]+")) || ':' in host)) {
        // OkHttp skips DNS for literal URLs. A transport-only name enables scoped
        // resolution while certificate verification and the HTTP host retain the saved IP.
        val transport = URI.create(origin).port.let { port ->
            "https://dualmesh-hotspot.invalid" + if (port == -1) "" else ":$port"
        }
        val verifier = http.hostnameVerifier
        PiHttpRoute(http.newBuilder().hostnameVerifier { _, session -> verifier.verify(host, session) }.build(),
            transport, URI.create(origin).rawAuthority)
    } else PiHttpRoute(http, origin, null)
}

internal class PiHostResolver(val hotspotOwner: InetAddress?,
                              private val lookupOnNetwork: (String) -> Array<InetAddress>) {
    fun lookup(host: String): List<InetAddress> =
        hotspotOwner?.let(::listOf) ?: lookupOnNetwork(host).toList()
}

internal fun samePiHost(origin: String, host: String): Boolean =
    URI.create(origin).host?.removeSurrounding("[", "]").equals(host.removeSurrounding("[", "]"), ignoreCase = true)
