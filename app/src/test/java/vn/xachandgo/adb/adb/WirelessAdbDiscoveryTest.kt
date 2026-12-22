package vn.xachandgo.adb.adb

import android.app.Application
import android.net.nsd.NsdServiceInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WirelessAdbDiscoveryTest {

    @Test
    fun `LocalEndpointSelector validates local addresses, strips IPv6 zones, and probes real loopback socket`() {
        assertEquals("fe80::1", LocalEndpointSelector.stripIpv6Zone("fe80::1%wlan0"))

        val locals = setOf("127.0.0.1", "192.168.1.44", "fe80::abc%wlan0")
        assertTrue(LocalEndpointSelector.isLocalHostAddress("127.0.0.1", locals))
        assertTrue(LocalEndpointSelector.isLocalHostAddress("192.168.1.44", locals))
        assertTrue(LocalEndpointSelector.isLocalHostAddress("fe80::abc%wlan0", locals))
        assertFalse(LocalEndpointSelector.isLocalHostAddress("192.168.1.99", locals))
        assertFalse(LocalEndpointSelector.isLocalHostAddress(null, locals))

        val candidates = LocalEndpointSelector.buildConnectCandidates("192.168.1.44", preferLoopback = true)
        assertEquals(listOf("127.0.0.1", "192.168.1.44"), candidates)

        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { sock ->
            val found = LocalEndpointSelector.probeReachableHost(candidates, sock.localPort, timeoutMs = 400)
            assertEquals("127.0.0.1", found)
        }
    }

    @Test
    fun `WirelessAdbDiscovery accepts Wi-Fi bound daemon even when 127_0_0_1 refuses (fixing AdbMdns bug)`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1", "192.168.1.77") },
            reachabilityProbe = { candidates, port ->
                // Simulate OEM adbd listening only on Wi-Fi IP 192.168.1.77:port (not 127.0.0.1)
                if ("192.168.1.77" in candidates && port == 39123) "192.168.1.77" else null
            }
        )

        val pairingInfo = NsdServiceInfo().apply {
            serviceName = "adb-pairing-device"
            port = 39123
            @Suppress("DEPRECATION")
            host = InetAddress.getByName("192.168.1.77")
        }
        discovery.handleResolvedService(AdbServiceType.TLS_PAIRING, pairingInfo)

        val ep = discovery.state.value.pairingEndpoint
        assertEquals("192.168.1.77", ep?.host)
        assertEquals(39123, ep?.port)

        // Foreign device on same LAN must be rejected!
        val foreignInfo = NsdServiceInfo().apply {
            serviceName = "someone-elses-phone"
            port = 40555
            @Suppress("DEPRECATION")
            host = InetAddress.getByName("192.168.1.250")
        }
        discovery.handleResolvedService(AdbServiceType.TLS_CONNECT, foreignInfo)
        assertNull(discovery.state.value.connectEndpoint)
    }

    @Test
    fun `WirelessAdbDiscovery updates connect endpoint cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1", "10.0.0.5") },
            reachabilityProbe = { _, _ -> "127.0.0.1" }
        )

        val connectInfo = NsdServiceInfo().apply {
            serviceName = "adb-connect-device"
            port = 42311
            @Suppress("DEPRECATION")
            host = InetAddress.getByName("10.0.0.5")
        }
        discovery.handleResolvedService(AdbServiceType.TLS_CONNECT, connectInfo)
        assertEquals(42311, discovery.state.value.connectEndpoint?.port)
        assertEquals("127.0.0.1", discovery.state.value.connectEndpoint?.host)
    }

    @Test
    fun `WirelessAdbDiscovery reference-counts owners so releasing one does not stop another`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1") },
            reachabilityProbe = { _, _ -> "127.0.0.1" }
        )

        discovery.startDiscovery(includePairing = true, includeConnect = true)
        assertEquals(1, discovery.activeOwnerCount)
        assertTrue(discovery.isOwnerActive("default"))

        discovery.acquire("notif_pairing", includePairing = true, includeConnect = true)
        assertEquals(2, discovery.activeOwnerCount)
        assertTrue(discovery.isOwnerActive("notif_pairing"))

        discovery.release("notif_pairing")
        assertEquals(1, discovery.activeOwnerCount)
        assertTrue(discovery.isOwnerActive("default"))
        assertFalse(discovery.isOwnerActive("notif_pairing"))

        discovery.stopDiscovery()
        assertEquals(0, discovery.activeOwnerCount)
    }

    @Test
    fun `WirelessAdbDiscovery prevents lost service from resurrecting during slow probe`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        lateinit var discovery: WirelessAdbDiscovery
        discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1") },
            reachabilityProbe = { _, _ ->
                // Simulate service disappearing while TCP reachability probe is in flight.
                discovery.handleServiceLost(AdbServiceType.TLS_CONNECT, "flaky-adb")
                "127.0.0.1"
            }
        )

        val connectInfo = NsdServiceInfo().apply {
            serviceName = "flaky-adb"
            port = 43333
            @Suppress("DEPRECATION")
            host = InetAddress.getByName("127.0.0.1")
        }
        discovery.handleResolvedService(AdbServiceType.TLS_CONNECT, connectInfo)
        assertNull(discovery.state.value.connectEndpoint)
    }
}
