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

    @Test
    fun `refreshConnectDiscovery while resolve is pending does not deadlock queue on stale onResolveFailed or onServiceResolved`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fakeNsd = FakeNsdOps()
        val discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1") },
            reachabilityProbe = { _, _ -> "127.0.0.1" },
            probeDispatcher = kotlinx.coroutines.Dispatchers.Unconfined
        ).apply {
            nsdOpsOverride = fakeNsd
        }

        // Case 1: stale onResolveFailed after refreshConnectDiscovery()
        discovery.startDiscovery(includePairing = false, includeConnect = true)
        val firstListener = fakeNsd.discoveryListenersFor(AdbServiceType.TLS_CONNECT.nsdType).last()
        firstListener.onServiceFound(makeService("adb-old-1", "127.0.0.1", 40001))
        assertEquals(1, fakeNsd.pendingResolves.size)
        val staleResolve1 = fakeNsd.pendingResolves.removeAt(0)

        discovery.refreshConnectDiscovery()
        val refreshedListener = fakeNsd.discoveryListenersFor(AdbServiceType.TLS_CONNECT.nsdType).last()
        refreshedListener.onServiceFound(makeService("adb-new-1", "127.0.0.1", 40002))
        // Queued behind in-flight stale resolve
        assertEquals(0, fakeNsd.pendingResolves.size)

        // Stale failure MUST release lock and drain queued new service
        staleResolve1.listener.onResolveFailed(staleResolve1.info, android.net.nsd.NsdManager.FAILURE_INTERNAL_ERROR)
        assertEquals(1, fakeNsd.pendingResolves.size)
        val newResolve1 = fakeNsd.pendingResolves.removeAt(0)
        assertEquals("adb-new-1", newResolve1.info.serviceName)

        newResolve1.listener.onServiceResolved(newResolve1.info)
        assertEquals(40002, discovery.state.value.connectEndpoint?.port)

        // Case 2: stale onServiceResolved after refreshConnectDiscovery() must not publish stale endpoint and must drain queue
        refreshedListener.onServiceFound(makeService("adb-old-2", "127.0.0.1", 40003))
        assertEquals(1, fakeNsd.pendingResolves.size)
        val staleResolve2 = fakeNsd.pendingResolves.removeAt(0)

        discovery.refreshConnectDiscovery()
        assertNull(discovery.state.value.connectEndpoint)
        val refreshedListener2 = fakeNsd.discoveryListenersFor(AdbServiceType.TLS_CONNECT.nsdType).last()
        refreshedListener2.onServiceFound(makeService("adb-new-2", "127.0.0.1", 40004))
        assertEquals(0, fakeNsd.pendingResolves.size)

        staleResolve2.listener.onServiceResolved(staleResolve2.info)
        assertNull("Stale resolved service must not publish endpoint", discovery.state.value.connectEndpoint)
        assertEquals(1, fakeNsd.pendingResolves.size)
        val newResolve2 = fakeNsd.pendingResolves.removeAt(0)
        assertEquals("adb-new-2", newResolve2.info.serviceName)

        newResolve2.listener.onServiceResolved(newResolve2.info)
        assertEquals(40004, discovery.state.value.connectEndpoint?.port)
    }

    @Test
    fun `stale resolve callback from before stop and restart does not clobber newer active resolve`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fakeNsd = FakeNsdOps()
        val discovery = WirelessAdbDiscovery(
            context = app,
            localAddressesProvider = { setOf("127.0.0.1") },
            reachabilityProbe = { _, _ -> "127.0.0.1" },
            probeDispatcher = kotlinx.coroutines.Dispatchers.Unconfined
        ).apply {
            nsdOpsOverride = fakeNsd
        }

        discovery.startDiscovery(includePairing = false, includeConnect = true)
        val gen1Listener = fakeNsd.discoveryListenersFor(AdbServiceType.TLS_CONNECT.nsdType).last()
        gen1Listener.onServiceFound(makeService("adb-gen1", "127.0.0.1", 41001))
        val gen1Resolve = fakeNsd.pendingResolves.removeAt(0)

        // Full stop resets activeResolveToken and restarts with a new resolve in flight.
        discovery.stopDiscovery()
        discovery.startDiscovery(includePairing = false, includeConnect = true)
        val gen2Listener = fakeNsd.discoveryListenersFor(AdbServiceType.TLS_CONNECT.nsdType).last()
        gen2Listener.onServiceFound(makeService("adb-gen2-a", "127.0.0.1", 41002))
        gen2Listener.onServiceFound(makeService("adb-gen2-b", "127.0.0.1", 41003))
        assertEquals(1, fakeNsd.pendingResolves.size)
        val gen2ResolveA = fakeNsd.pendingResolves.removeAt(0)
        assertEquals("adb-gen2-a", gen2ResolveA.info.serviceName)

        // Stale gen1 callback must NOT start gen2-b while gen2-a is still in flight.
        gen1Resolve.listener.onResolveFailed(gen1Resolve.info, android.net.nsd.NsdManager.FAILURE_INTERNAL_ERROR)
        assertEquals(0, fakeNsd.pendingResolves.size)

        // Completing gen2-a releases the token and drains gen2-b.
        gen2ResolveA.listener.onServiceResolved(gen2ResolveA.info)
        assertEquals(1, fakeNsd.pendingResolves.size)
        assertEquals("adb-gen2-b", fakeNsd.pendingResolves[0].info.serviceName)
    }

    private fun makeService(name: String, ip: String, portNum: Int): NsdServiceInfo =
        NsdServiceInfo().apply {
            serviceName = name
            port = portNum
            @Suppress("DEPRECATION")
            host = InetAddress.getByName(ip)
        }

    private class FakeNsdOps : WirelessAdbDiscovery.NsdOps {
        data class PendingResolve(
            val info: NsdServiceInfo,
            val listener: android.net.nsd.NsdManager.ResolveListener
        )

        private val discoveryListeners = mutableListOf<Pair<String, android.net.nsd.NsdManager.DiscoveryListener>>()
        val pendingResolves = mutableListOf<PendingResolve>()

        fun discoveryListenersFor(serviceType: String): List<android.net.nsd.NsdManager.DiscoveryListener> =
            discoveryListeners.filter { it.first == serviceType }.map { it.second }

        override fun discoverServices(
            serviceType: String,
            protocolType: Int,
            listener: android.net.nsd.NsdManager.DiscoveryListener
        ) {
            discoveryListeners += serviceType to listener
        }

        override fun stopServiceDiscovery(listener: android.net.nsd.NsdManager.DiscoveryListener) = Unit

        override fun resolveService(
            serviceInfo: NsdServiceInfo,
            listener: android.net.nsd.NsdManager.ResolveListener
        ) {
            pendingResolves += PendingResolve(serviceInfo, listener)
        }
    }
}
