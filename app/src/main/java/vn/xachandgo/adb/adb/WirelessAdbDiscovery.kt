package vn.xachandgo.adb.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

enum class AdbServiceType(val nsdType: String) {
    TLS_PAIRING("_adb-tls-pairing._tcp."),
    TLS_CONNECT("_adb-tls-connect._tcp."),
    TCP_ADB("_adb._tcp.")
}

data class DiscoveredAdbEndpoint(
    val serviceType: AdbServiceType,
    val host: String,
    val port: Int,
    val serviceName: String = "",
    val discoveredAtMs: Long = System.currentTimeMillis()
)

data class DiscoveredAdbState(
    val pairingEndpoint: DiscoveredAdbEndpoint? = null,
    val connectEndpoint: DiscoveredAdbEndpoint? = null,
    val isScanningPairing: Boolean = false,
    val isScanningConnect: Boolean = false
)

/**
 * Pure helper validating and selecting reachable loopback/local host candidates from mDNS results.
 * Fixes libadb-android's AdbMdns bug where `ServerSocket.bind(127.0.0.1)` falsely rejected daemons
 * bound on the device's Wi-Fi interface IP.
 */
object LocalEndpointSelector {

    fun stripIpv6Zone(address: String): String =
        address.substringBefore('%').trim()

    fun isLocalHostAddress(
        candidateAddress: String?,
        localAddresses: Set<String>
    ): Boolean {
        if (candidateAddress.isNullOrBlank()) return false
        val normalized = stripIpv6Zone(candidateAddress)
        if (normalized == "127.0.0.1" || normalized == "::1" || normalized.equals("localhost", ignoreCase = true)) {
            return true
        }
        return localAddresses.any { stripIpv6Zone(it).equals(normalized, ignoreCase = true) }
    }

    fun collectLocalInterfaceAddresses(): Set<String> {
        val result = linkedSetOf("127.0.0.1", "::1")
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    addr.hostAddress?.let { result += stripIpv6Zone(it) }
                }
            }
        }
        return result
    }

    fun buildConnectCandidates(resolvedHost: String?, preferLoopback: Boolean = true): List<String> {
        val clean = resolvedHost?.let { stripIpv6Zone(it) }?.takeIf { it.isNotBlank() }
        return if (preferLoopback) {
            listOfNotNull("127.0.0.1", clean).distinct()
        } else {
            listOfNotNull(clean, "127.0.0.1").distinct()
        }
    }

    fun probeReachableHost(
        candidates: List<String>,
        port: Int,
        timeoutMs: Int = 450
    ): String? {
        if (port !in 1..65535) return null
        for (host in candidates) {
            val reachable = runCatching {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(host, port), timeoutMs)
                    true
                }
            }.getOrDefault(false)
            if (reachable) return host
        }
        return null
    }
}

interface WirelessDiscoveryGateway {
    val state: StateFlow<DiscoveredAdbState>
    fun startDiscovery(includePairing: Boolean = true, includeConnect: Boolean = true)
    fun refreshConnectDiscovery() {}
    fun stopDiscovery()
}

/**
 * Resilient mDNS (NsdManager) service discovery for Android 11+ Wireless Debugging.
 * Serializes `resolveService` callbacks (preventing older Android NsdManager busy errors) and
 * validates local interface + TCP reachability for both `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`.
 */
class WirelessAdbDiscovery(
    context: Context,
    private val localAddressesProvider: () -> Set<String> = { LocalEndpointSelector.collectLocalInterfaceAddresses() },
    private val reachabilityProbe: (List<String>, Int) -> String? = { hosts, port ->
        LocalEndpointSelector.probeReachableHost(hosts, port)
    }
) : WirelessDiscoveryGateway {

    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? by lazy {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }

    private val _state = MutableStateFlow(DiscoveredAdbState())
    override val state: StateFlow<DiscoveredAdbState> = _state.asStateFlow()

    private val resolveQueue = ConcurrentLinkedQueue<Pair<AdbServiceType, NsdServiceInfo>>()
    private val resolving = AtomicBoolean(false)

    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null

    @Synchronized
    override fun startDiscovery(includePairing: Boolean, includeConnect: Boolean) {
        val manager = nsdManager ?: return
        if (includePairing && pairingListener == null) {
            val listener = createDiscoveryListener(AdbServiceType.TLS_PAIRING)
            pairingListener = listener
            _state.update { it.copy(isScanningPairing = true) }
            runCatching {
                manager.discoverServices(AdbServiceType.TLS_PAIRING.nsdType, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                pairingListener = null
                _state.update { it.copy(isScanningPairing = false) }
            }
        }
        if (includeConnect && connectListener == null) {
            val listener = createDiscoveryListener(AdbServiceType.TLS_CONNECT)
            connectListener = listener
            _state.update { it.copy(isScanningConnect = true) }
            runCatching {
                manager.discoverServices(AdbServiceType.TLS_CONNECT.nsdType, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                connectListener = null
                _state.update { it.copy(isScanningConnect = false) }
            }
        }
    }

    @Synchronized
    override fun refreshConnectDiscovery() {
        val manager = nsdManager
        connectListener?.let { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        connectListener = null
        _state.update { it.copy(connectEndpoint = null, isScanningConnect = false) }
        startDiscovery(includePairing = false, includeConnect = true)
    }

    @Synchronized
    override fun stopDiscovery() {
        val manager = nsdManager
        pairingListener?.let { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        connectListener?.let { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        pairingListener = null
        connectListener = null
        resolveQueue.clear()
        resolving.set(false)
        _state.update { it.copy(isScanningPairing = false, isScanningConnect = false) }
    }

    private fun createDiscoveryListener(type: AdbServiceType): NsdManager.DiscoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                resolveQueue.offer(type to serviceInfo)
                drainResolveQueue()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val lostName = serviceInfo.serviceName ?: return
                _state.update { cur ->
                    when (type) {
                        AdbServiceType.TLS_PAIRING -> if (cur.pairingEndpoint?.serviceName == lostName) {
                            cur.copy(pairingEndpoint = null)
                        } else cur
                        AdbServiceType.TLS_CONNECT -> if (cur.connectEndpoint?.serviceName == lostName) {
                            cur.copy(connectEndpoint = null)
                        } else cur
                        AdbServiceType.TCP_ADB -> cur
                    }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(this@WirelessAdbDiscovery) {
                    if (type == AdbServiceType.TLS_PAIRING) pairingListener = null
                    if (type == AdbServiceType.TLS_CONNECT) connectListener = null
                }
                _state.update {
                    when (type) {
                        AdbServiceType.TLS_PAIRING -> it.copy(isScanningPairing = false)
                        AdbServiceType.TLS_CONNECT -> it.copy(isScanningConnect = false)
                        AdbServiceType.TCP_ADB -> it
                    }
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

    private fun drainResolveQueue() {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        val (type, info) = next
        val manager = nsdManager
        if (manager == null) {
            resolving.set(false)
            return
        }
        try {
            @Suppress("DEPRECATION")
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    resolving.set(false)
                    drainResolveQueue()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    handleResolvedService(type, serviceInfo)
                    resolving.set(false)
                    drainResolveQueue()
                }
            })
        } catch (_: Throwable) {
            resolving.set(false)
            drainResolveQueue()
        }
    }

    internal fun handleResolvedService(type: AdbServiceType, serviceInfo: NsdServiceInfo) {
        val port = serviceInfo.port
        if (port !in 1..65535) return
        @Suppress("DEPRECATION")
        val resolvedAddr: InetAddress? = serviceInfo.host
        val resolvedIp = resolvedAddr?.hostAddress?.let { LocalEndpointSelector.stripIpv6Zone(it) }
        val localSet = localAddressesProvider()
        if (!LocalEndpointSelector.isLocalHostAddress(resolvedIp, localSet)) {
            return
        }
        val preferLoopback = resolvedAddr is Inet4Address || resolvedIp == "127.0.0.1"
        val candidates = LocalEndpointSelector.buildConnectCandidates(resolvedIp, preferLoopback)
        val reachableHost = reachabilityProbe(candidates, port) ?: return
        val endpoint = DiscoveredAdbEndpoint(
            serviceType = type,
            host = reachableHost,
            port = port,
            serviceName = serviceInfo.serviceName.orEmpty()
        )
        _state.update { cur ->
            when (type) {
                AdbServiceType.TLS_PAIRING -> cur.copy(pairingEndpoint = endpoint)
                AdbServiceType.TLS_CONNECT -> cur.copy(connectEndpoint = endpoint)
                AdbServiceType.TCP_ADB -> cur
            }
        }
    }
}
