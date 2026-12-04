package com.dualmesh.hub

import java.net.InetAddress
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test

class PiHotspotRoutingTest {
    @Test fun hotspotUsesDiscoveredAddressOnlyForThePiTransport() {
        val address = InetAddress.getByName("192.168.25.1")
        val resolver = PiHostResolver(address) { error("Should use the hotspot owner") }
        assertEquals(listOf(address), resolver.lookup("dualmesh.local"))
        assertTrue(samePiHost("https://dualmesh.local:8080", "DualMesh.local"))
        assertFalse(samePiHost("https://dualmesh.local:8080", "github.com"))
    }

    @Test fun lanFallbackUsesTheSelectedNetworkResolver() {
        val address = InetAddress.getByName("10.42.0.1")
        val resolver = PiHostResolver(null) { name ->
            assertEquals("dualmesh.local", name)
            arrayOf(address)
        }
        assertEquals(listOf(address), resolver.lookup("dualmesh.local"))
    }

    @Test fun discoveredTransportKeepsSavedIpIdentityAndRejectsMismatches() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("192.168.25.1").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            val loopback = InetAddress.getByName("127.0.0.1")
            server.start(loopback, 0)
            val client = OkHttpClient.Builder()
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                        assertEquals("dualmesh-hotspot.invalid", hostname)
                        return listOf(loopback)
                    }
                }).build()
            fun fetch(host: String) {
                val route = piHttpRoute(client, "https://$host:${server.port}", true)
                val request = Request.Builder().url(route.transportOrigin + "/api/monitor")
                    .header("Host", requireNotNull(route.hostHeader)).build()
                route.client.newCall(request).execute().use { assertTrue(it.isSuccessful) }
            }
            server.enqueue(MockResponse().setBody("{}"))
            fetch("192.168.25.1")
            val observed = server.takeRequest()
            assertEquals("192.168.25.1:${server.port}", observed.getHeader(":authority") ?: observed.getHeader("Host"))
            assertThrows(SSLPeerUnverifiedException::class.java) { fetch("192.168.25.2") }
        }
    }
}
